package org.airysdark.apide;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Extracts a previously downloaded library archive into a new, isolated staging directory.
 * It never activates packages, executes content, or writes to a final installation location.
 */
public final class CustomPackageArchiveExtractor {
    private static final int BUFFER_SIZE = 8192;

    private CustomPackageArchiveExtractor() { }

    /**
     * Re-verifies size and SHA-256, preflights ZIP metadata, then extracts into a new child
     * directory under stagingRoot. The caller owns the returned directory and must not activate
     * it until package layout and compatibility checks have completed.
     */
    public static File extractVerifiedArchive(File verifiedArchive,
            CustomBoardPackageManifest.Artifact artifact, File stagingRoot) throws IOException {
        if (verifiedArchive == null || artifact == null || stagingRoot == null) {
            throw new IllegalArgumentException("Verified archive, artifact, and staging root are required.");
        }
        if (!"arduino-library-archive".equals(artifact.kind)) {
            throw new IOException("Only Arduino library archives can be extracted by this component.");
        }
        if (!verifiedArchive.isFile() || verifiedArchive.length() != artifact.sizeBytes
                || artifact.sizeBytes <= 0
                || artifact.sizeBytes > CustomBoardPackageManifest.MAX_ARTIFACT_BYTES) {
            throw new IOException("Archive size does not match the verified manifest.");
        }
        if (!artifact.sha256.equalsIgnoreCase(hashFile(verifiedArchive))) {
            throw new IOException("Archive SHA-256 no longer matches the manifest.");
        }
        CustomPackageArchiveInspector.Report report =
                CustomPackageArchiveInspector.inspect(verifiedArchive);

        if (!stagingRoot.exists() && !stagingRoot.mkdirs()) {
            throw new IOException("Cannot create package staging root.");
        }
        if (!stagingRoot.isDirectory()) throw new IOException("Package staging root is not a directory.");

        String safeId = artifact.id.replaceAll("[^a-zA-Z0-9._-]", "_");
        File destination = new File(stagingRoot, safeId + ".extracting");
        if (destination.exists()) throw new IOException("Extraction staging destination already exists.");
        File canonicalRoot = stagingRoot.getCanonicalFile();
        if (!destination.getCanonicalFile().getParentFile().equals(canonicalRoot)) {
            throw new IOException("Extraction destination escapes the staging root.");
        }
        if (!destination.mkdir()) throw new IOException("Cannot create isolated extraction directory.");

        boolean success = false;
        try {
            long totalWritten = 0;
            int entriesSeen = 0;
            Set<String> writtenPaths = new HashSet<>();
            try (ZipFile zip = new ZipFile(verifiedArchive)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (++entriesSeen > CustomPackageArchiveInspector.MAX_ENTRIES) {
                        throw new IOException("Archive contains too many entries.");
                    }
                    String name = validateEntryName(entry.getName());
                    if (!writtenPaths.add(name)) throw new IOException("Duplicate archive path: " + name);

                    File output = new File(destination, name);
                    File canonicalOutput = output.getCanonicalFile();
                    String rootPrefix = canonicalRootPath(destination);
                    if (!canonicalOutput.getPath().startsWith(rootPrefix)) {
                        throw new IOException("Archive path escapes extraction staging.");
                    }

                    if (entry.isDirectory()) {
                        if (output.exists() && !output.isDirectory()) {
                            throw new IOException("Archive directory conflicts with an existing file.");
                        }
                        if (!output.exists() && !output.mkdirs()) {
                            throw new IOException("Cannot create archive directory.");
                        }
                        continue;
                    }

                    long declared = entry.getSize();
                    if (declared < 0 || declared > CustomPackageArchiveInspector.MAX_ENTRY_BYTES) {
                        throw new IOException("Archive entry has unknown or excessive declared size.");
                    }
                    File parent = output.getParentFile();
                    if (parent == null || (!parent.exists() && !parent.mkdirs()) || !parent.isDirectory()) {
                        throw new IOException("Cannot create archive entry parent directory.");
                    }
                    if (output.exists() || !output.createNewFile()) {
                        throw new IOException("Refusing to overwrite an extraction staging file.");
                    }

                    long entryWritten = 0;
                    try (InputStream input = new BufferedInputStream(zip.getInputStream(entry));
                         FileOutputStream stream = new FileOutputStream(output, false)) {
                        byte[] buffer = new byte[BUFFER_SIZE];
                        int count;
                        while ((count = input.read(buffer)) != -1) {
                            if (count == 0) continue;
                            entryWritten += count;
                            if (entryWritten > CustomPackageArchiveInspector.MAX_ENTRY_BYTES
                                    || totalWritten > CustomPackageArchiveInspector.MAX_EXPANDED_BYTES - count) {
                                throw new IOException("Actual expanded archive data exceeds allowed limits.");
                            }
                            totalWritten += count;
                            stream.write(buffer, 0, count);
                        }
                        stream.getFD().sync();
                    }
                    if (entryWritten != declared) {
                        throw new IOException("Extracted entry size differs from ZIP metadata.");
                    }
                }
            }
            if (entriesSeen != report.entryCount || totalWritten > CustomPackageArchiveInspector.MAX_EXPANDED_BYTES) {
                throw new IOException("Archive changed or exceeded limits during extraction.");
            }
            success = true;
            return destination;
        } finally {
            if (!success) deleteTree(destination);
        }
    }

    /** Extracts and validates a library as one staging operation; invalid layouts are removed. */
    public static final class ValidatedLibrary {
        public final File directory;
        public final CustomArduinoLibraryValidator.Report layout;

        private ValidatedLibrary(File directory, CustomArduinoLibraryValidator.Report layout) {
            this.directory = directory;
            this.layout = layout;
        }
    }

    public static ValidatedLibrary extractAndValidateLibrary(File verifiedArchive,
            CustomBoardPackageManifest.Artifact artifact, File stagingRoot) throws IOException {
        File extracted = extractVerifiedArchive(verifiedArchive, artifact, stagingRoot);
        try {
            return new ValidatedLibrary(extracted, CustomArduinoLibraryValidator.validate(extracted));
        } catch (IOException invalidLayout) {
            deleteTree(extracted);
            throw new IOException("Extracted archive failed Arduino library layout validation: "
                    + invalidLayout.getMessage(), invalidLayout);
        }
    }

    private static String canonicalRootPath(File directory) throws IOException {
        String path = directory.getCanonicalPath();
        return path.endsWith(File.separator) ? path : path + File.separator;
    }

    private static String validateEntryName(String raw) throws IOException {
        if (raw == null || raw.isEmpty() || raw.indexOf('\0') >= 0
                || raw.indexOf('\\') >= 0 || raw.startsWith("/")
                || raw.matches("^[A-Za-z]:.*") || raw.indexOf(':') >= 0) {
            throw new IOException("Archive contains an unsafe path.");
        }
        String[] parts = raw.split("/", -1);
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty() && i == parts.length - 1 && raw.endsWith("/")) continue;
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                throw new IOException("Archive contains path traversal or an empty path segment.");
            }
        }
        return raw.endsWith("/") ? raw.substring(0, raw.length() - 1) : raw;
    }

    private static String hashFile(File file) throws IOException {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is unavailable.", e);
        }
        try (InputStream input = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder out = new StringBuilder(64);
        for (byte b : digest.digest()) out.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return out.toString();
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}

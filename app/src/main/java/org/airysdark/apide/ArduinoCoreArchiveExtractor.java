package org.airysdark.apide;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Extracts a fully preflighted Arduino ZIP batch into isolated staging directories.
 * This is not activation or installation: it never executes archive contents or writes to the
 * final destination. It deliberately inherits the current bounded ZIP policy; larger core
 * archives and ZIP64 remain unsupported until a separately bounded inspector is implemented.
 */
public final class ArduinoCoreArchiveExtractor {
    private static final int BUFFER_SIZE = 8192;

    public static final class Result {
        public final List<File> extractedDirectories;
        private Result(List<File> directories) {
            this.extractedDirectories = Collections.unmodifiableList(new ArrayList<>(directories));
        }
    }

    private ArduinoCoreArchiveExtractor() { }

    public static Result extractValidatedBatch(ArduinoArtifactBatchStager.Result staged,
            ArduinoArtifactBatchValidator.Result validated, CustomPackageInstallJournal journal,
            File extractionRoot) throws IOException {
        if (staged == null || validated == null || journal == null || extractionRoot == null) {
            throw new IllegalArgumentException("Staged batch, validated batch, journal and extraction root are required.");
        }
        CustomPackageInstallJournal.Transaction tx = journal.read();
        if (tx == null || tx.stage != CustomPackageInstallJournal.Stage.VALIDATED) {
            throw new IOException("Journal must be VALIDATED before extraction.");
        }
        // Extraction is permitted only beneath this transaction's staging directory, never in
        // the final destination or an unrelated caller-selected path.
        File stagingRoot = new File(tx.stagingPath).getCanonicalFile();
        File destinationRoot = new File(tx.destinationPath).getCanonicalFile();
        File requestedRoot = extractionRoot.getCanonicalFile();
        String stagingPrefix = stagingRoot.getPath() + File.separator;
        String destinationPrefix = destinationRoot.getPath() + File.separator;
        if (requestedRoot.equals(stagingRoot) || !requestedRoot.getPath().startsWith(stagingPrefix)) {
            throw new IOException("Extraction root must be a child of the transaction staging directory.");
        }
        if (requestedRoot.equals(destinationRoot)
                || requestedRoot.getPath().startsWith(destinationPrefix)
                || destinationRoot.getPath().startsWith(requestedRoot.getPath() + File.separator)) {
            throw new IOException("Extraction staging must not overlap the installation destination.");
        }
        if (staged.artifacts.size() != validated.artifacts.size() || staged.artifacts.isEmpty()) {
            throw new IOException("Staged and validated artifact batches do not match.");
        }
        if (!extractionRoot.exists() && !extractionRoot.mkdirs()) {
            throw new IOException("Cannot create extraction staging root.");
        }
        if (!extractionRoot.isDirectory()) throw new IOException("Extraction staging root is not a directory.");

        List<File> outputs = new ArrayList<>();
        try {
            for (int i = 0; i < staged.artifacts.size(); i++) {
                ArduinoArtifactBatchStager.StagedArtifact stagedArtifact = staged.artifacts.get(i);
                ArduinoArtifactBatchValidator.ValidatedArtifact validatedArtifact = validated.artifacts.get(i);
                if (stagedArtifact == null || validatedArtifact == null
                        || !stagedArtifact.artifactId.equals(validatedArtifact.artifactId)
                        || !stagedArtifact.file.equals(validatedArtifact.archive)) {
                    throw new IOException("Staged and validated artifact identity mismatch.");
                }
                outputs.add(extractOne(stagedArtifact, extractionRoot));
            }
            journal.advance(CustomPackageInstallJournal.Stage.EXTRACTED);
            return new Result(outputs);
        } catch (IOException | RuntimeException failure) {
            for (File output : outputs) {
                try { deleteTree(output); } catch (IOException cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            try {
                journal.advance(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED);
            } catch (IOException | RuntimeException journalFailure) {
                failure.addSuppressed(journalFailure);
            }
            throw failure;
        }
    }

    private static File extractOne(ArduinoArtifactBatchStager.StagedArtifact artifact,
            File extractionRoot) throws IOException {
        if (artifact.expectedSha256 == null || !artifact.expectedSha256.matches("(?i)[0-9a-f]{64}")) {
            throw new IOException("Expected SHA-256 is missing for " + artifact.artifactId);
        }
        if (artifact.file == null || !artifact.file.isFile() || artifact.file.length() != artifact.sizeBytes) {
            throw new IOException("Staged archive size changed before extraction: " + artifact.artifactId);
        }
        if (!artifact.expectedSha256.equalsIgnoreCase(ArduinoArtifactDownloader.hashFile(artifact.file))) {
            throw new IOException("Staged archive SHA-256 changed before extraction: " + artifact.artifactId);
        }
        CustomPackageArchiveInspector.Report report = CustomPackageArchiveInspector.inspect(artifact.file);

        String safeId = artifact.artifactId.replaceAll("[^A-Za-z0-9._-]", "_");
        if (safeId.isEmpty() || safeId.equals(".") || safeId.equals("..")) {
            throw new IOException("Invalid extraction artifact identifier.");
        }
        File root = extractionRoot.getCanonicalFile();
        File destination = new File(root, safeId + ".extracting");
        if (destination.exists()) throw new IOException("Extraction destination already exists: " + safeId);
        if (!destination.getCanonicalFile().getParentFile().equals(root)) {
            throw new IOException("Extraction destination escapes staging root.");
        }
        if (!destination.mkdir()) throw new IOException("Cannot create isolated extraction directory.");

        boolean success = false;
        try {
            long totalWritten = 0;
            int entriesSeen = 0;
            Set<String> names = new HashSet<>();
            String rootPrefix = destination.getCanonicalPath() + File.separator;
            try (ZipFile zip = new ZipFile(artifact.file)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (++entriesSeen > CustomPackageArchiveInspector.MAX_ENTRIES) {
                        throw new IOException("Archive contains too many entries.");
                    }
                    String name = validateName(entry.getName());
                    if (!names.add(name)) throw new IOException("Duplicate archive path: " + name);
                    File output = new File(destination, name);
                    if (!output.getCanonicalPath().startsWith(rootPrefix)) {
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
                        throw new IOException("Cannot create archive entry parent.");
                    }
                    if (output.exists() || !output.createNewFile()) {
                        throw new IOException("Refusing to overwrite an extraction file.");
                    }
                    long entryWritten = 0;
                    try (InputStream input = new BufferedInputStream(zip.getInputStream(entry));
                         FileOutputStream out = new FileOutputStream(output, false)) {
                        byte[] buffer = new byte[BUFFER_SIZE];
                        int count;
                        while ((count = input.read(buffer)) != -1) {
                            if (count == 0) continue;
                            entryWritten += count;
                            if (entryWritten > CustomPackageArchiveInspector.MAX_ENTRY_BYTES
                                    || totalWritten > CustomPackageArchiveInspector.MAX_EXPANDED_BYTES - count) {
                                throw new IOException("Actual expanded data exceeds archive limits.");
                            }
                            totalWritten += count;
                            out.write(buffer, 0, count);
                        }
                        out.getFD().sync();
                    }
                    if (entryWritten != declared) throw new IOException("Extracted size differs from ZIP metadata.");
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

    private static String validateName(String raw) throws IOException {
        if (raw == null || raw.isEmpty() || raw.indexOf('\0') >= 0 || raw.indexOf('\\') >= 0
                || raw.startsWith("/") || raw.matches("^[A-Za-z]:.*") || raw.indexOf(':') >= 0) {
            throw new IOException("Archive contains an unsafe path.");
        }
        boolean trailingSlash = raw.endsWith("/");
        String[] parts = raw.split("/", -1);
        StringBuilder normalized = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty() && trailingSlash && i == parts.length - 1) continue;
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new IOException("Archive contains path traversal or empty path segment.");
            }
            if (normalized.length() > 0) normalized.append('/');
            normalized.append(part);
        }
        if (normalized.length() == 0) throw new IOException("Archive path is empty.");
        return normalized.toString();
    }

    private static void deleteTree(File file) throws IOException {
        if (!file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("Cannot enumerate partial extraction for cleanup.");
            for (File child : children) deleteTree(child);
        }
        if (!file.delete()) throw new IOException("Cannot remove partial extraction: " + file.getName());
    }
}

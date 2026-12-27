package org.airysdark.apide;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Installs the repository's bundled ArduinoHardware tree, including its tools directory, into app-private storage.
 *
 * The archive can contain large toolchain files. Bundling files does not prove that every binary
 * is present, executable, or compatible with Android; runtime checks remain separate.
 */
public final class ArduinoHardwareBundleInstaller {
    public static final String ASSET_NAME = "arduino-hardware.zip";
    public static final String BUNDLE_VERSION = "1";
    public static final int MAX_ENTRIES = 5000;
    // ArduinoHardware/ArduinoHardware/tools is a large vendored tree; the previous 64 MiB cap
    // rejected it before the bundled tools could be installed.
    public static final long MAX_EXPANDED_BYTES = 1024L * 1024L * 1024L;
    public static final long MAX_ENTRY_BYTES = 512L * 1024L * 1024L;
    private static final int BUFFER_SIZE = 32768;
    private static final String MARKER = ".ap-ide-hardware-bundle-version";

    public static final class Result {
        public final File directory;
        public final boolean alreadyInstalled;
        public final int files;
        public final long expandedBytes;

        private Result(File directory, boolean alreadyInstalled, int files, long expandedBytes) {
            this.directory = directory;
            this.alreadyInstalled = alreadyInstalled;
            this.files = files;
            this.expandedBytes = expandedBytes;
        }
    }

    private ArduinoHardwareBundleInstaller() { }

    public static Result install(InputStream bundledZip, File parent) throws IOException {
        if (bundledZip == null || parent == null) {
            throw new IllegalArgumentException("Bundled archive and destination parent are required.");
        }
        File canonicalParent = parent.getCanonicalFile();
        if (!canonicalParent.isDirectory() && !canonicalParent.mkdirs()) {
            throw new IOException("Cannot create private Arduino hardware storage.");
        }
        File destination = new File(canonicalParent, "hardware-source").getCanonicalFile();
        if (!destination.getParentFile().equals(canonicalParent)) {
            throw new IOException("Hardware destination escapes private storage.");
        }
        File marker = new File(destination, MARKER);
        if (destination.isDirectory() && marker.isFile()) {
            String version = new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8).trim();
            if (BUNDLE_VERSION.equals(version)) return new Result(destination, true, 0, 0);
            throw new IOException("A different hardware bundle is installed; remove it through AP-IDE before upgrading.");
        }
        if (destination.exists()) {
            throw new IOException("Incomplete hardware-source directory exists. It was preserved for inspection.");
        }

        File archive = File.createTempFile("arduino-hardware-", ".zip", canonicalParent);
        File staging = new File(canonicalParent, "hardware-source.installing");
        try {
            try (FileOutputStream output = new FileOutputStream(archive)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int count;
                while ((count = bundledZip.read(buffer)) != -1) {
                    if (count > 0) output.write(buffer, 0, count);
                }
                output.getFD().sync();
            }
            if (staging.exists() || !staging.mkdir()) {
                throw new IOException("Hardware staging directory already exists or cannot be created.");
            }
            int files = 0;
            long expanded = 0;
            Set<String> seen = new HashSet<>();
            String prefix = staging.getCanonicalPath() + File.separator;
            try (ZipFile zip = new ZipFile(archive)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                int countEntries = 0;
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (++countEntries > MAX_ENTRIES) throw new IOException("Hardware bundle has too many entries.");
                    String name = safeName(entry.getName());
                    if (!seen.add(name)) throw new IOException("Hardware bundle has duplicate path: " + name);
                    File output = new File(staging, name);
                    String canonicalOutput = output.getCanonicalPath();
                    if (!canonicalOutput.startsWith(prefix)) throw new IOException("Hardware bundle path escapes staging.");
                    if (entry.isDirectory()) {
                        if (!output.isDirectory() && !output.mkdirs()) throw new IOException("Cannot create hardware directory.");
                        continue;
                    }
                    long declared = entry.getSize();
                    if (declared < 0 || declared > MAX_ENTRY_BYTES) throw new IOException("Hardware file size is invalid or excessive.");
                    File outputParent = output.getParentFile();
                    if (outputParent == null || (!outputParent.isDirectory() && !outputParent.mkdirs())) {
                        throw new IOException("Cannot create hardware file parent.");
                    }
                    long written = 0;
                    try (InputStream input = new BufferedInputStream(zip.getInputStream(entry));
                         BufferedOutputStream target = new BufferedOutputStream(new FileOutputStream(output))) {
                        byte[] buffer = new byte[BUFFER_SIZE];
                        int read;
                        while ((read = input.read(buffer)) != -1) {
                            if (read == 0) continue;
                            written += read;
                            if (written > MAX_ENTRY_BYTES || expanded > MAX_EXPANDED_BYTES - read) {
                                throw new IOException("Hardware bundle exceeds expanded-size limits.");
                            }
                            expanded += read;
                            target.write(buffer, 0, read);
                        }
                    }
                    if (written != declared) throw new IOException("Hardware file length differs from archive metadata.");
                    files++;
                }
            }
            if (files == 0 || expanded == 0) throw new IOException("Hardware bundle is empty.");
            Files.write(new File(staging, MARKER).toPath(), BUNDLE_VERSION.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(staging.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(staging.toPath(), destination.toPath());
            }
            return new Result(destination, false, files, expanded);
        } catch (IOException | RuntimeException failure) {
            // Keep failed staging data for inspection instead of recursively deleting unknown data.
            throw failure;
        } finally {
            if (archive.exists() && !archive.delete()) archive.deleteOnExit();
        }
    }

    private static String safeName(String raw) throws IOException {
        if (raw == null || raw.isEmpty() || raw.indexOf('\0') >= 0 || raw.indexOf('\\') >= 0
                || raw.startsWith("/") || raw.matches("^[A-Za-z]:.*") || raw.indexOf(':') >= 0) {
            throw new IOException("Hardware bundle contains an unsafe path.");
        }
        String[] parts = raw.split("/", -1);
        StringBuilder normalized = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty() && i == parts.length - 1) continue;
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new IOException("Hardware bundle contains path traversal.");
            }
            if (normalized.length() > 0) normalized.append(File.separatorChar);
            normalized.append(part);
        }
        if (normalized.length() == 0) throw new IOException("Hardware bundle path is empty.");
        return normalized.toString();
    }
}

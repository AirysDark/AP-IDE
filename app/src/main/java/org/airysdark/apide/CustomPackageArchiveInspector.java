package org.airysdark.apide;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Performs a bounded, read-only inspection of a library ZIP before extraction.
 * This class never extracts files. Unix symlink metadata is not exposed by
 * java.util.zip.ZipEntry on Android, so callers must not treat this as the
 * final installation gate until symlink detection is implemented.
 */
public final class CustomPackageArchiveInspector {
    public static final long MAX_ARCHIVE_BYTES = 100L * 1024L * 1024L;
    public static final long MAX_EXPANDED_BYTES = 200L * 1024L * 1024L;
    public static final long MAX_ENTRY_BYTES = 50L * 1024L * 1024L;
    public static final int MAX_ENTRIES = 5000;

    private CustomPackageArchiveInspector() { }

    public static final class Report {
        public final int entryCount;
        public final int fileCount;
        public final long expandedBytes;
        public final Set<String> paths;

        private Report(int entryCount, int fileCount, long expandedBytes, Set<String> paths) {
            this.entryCount = entryCount;
            this.fileCount = fileCount;
            this.expandedBytes = expandedBytes;
            this.paths = Collections.unmodifiableSet(paths);
        }
    }

    /** Validates entry paths and declared expansion limits without writing files. */
    public static Report inspect(File archive) throws IOException {
        if (archive == null || !archive.isFile()) throw new IOException("Archive file is missing.");
        if (archive.length() <= 0 || archive.length() > MAX_ARCHIVE_BYTES) {
            throw new IOException("Archive size is outside the allowed 1–100 MiB range.");
        }

        Set<String> paths = new HashSet<>();
        long expanded = 0;
        int entries = 0;
        int files = 0;
        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> enumeration = zip.entries();
            while (enumeration.hasMoreElements()) {
                ZipEntry entry = enumeration.nextElement();
                if (++entries > MAX_ENTRIES) throw new IOException("Archive contains too many entries.");
                String path = validatePath(entry.getName());
                if (!paths.add(path)) throw new IOException("Archive contains duplicate/conflicting path: " + path);

                long size = entry.getSize();
                long compressed = entry.getCompressedSize();
                if (size < 0 || compressed < 0) throw new IOException("Archive entry has unknown size: " + path);
                if (size > MAX_ENTRY_BYTES) throw new IOException("Archive entry exceeds 50 MiB: " + path);
                if (expanded > MAX_EXPANDED_BYTES - size) {
                    throw new IOException("Archive expanded size exceeds 200 MiB.");
                }
                expanded += size;
                if (!entry.isDirectory()) files++;
            }
        } catch (IllegalArgumentException e) {
            throw new IOException("Malformed ZIP archive.", e);
        }
        if (entries == 0 || files == 0) throw new IOException("Archive contains no files.");
        return new Report(entries, files, expanded, paths);
    }

    private static String validatePath(String raw) throws IOException {
        if (raw == null || raw.isEmpty() || raw.indexOf('\0') >= 0) {
            throw new IOException("Archive contains an empty or invalid path.");
        }
        if (raw.indexOf('\\') >= 0 || raw.startsWith("/") || raw.startsWith("\\")
                || raw.matches("^[A-Za-z]:.*")) {
            throw new IOException("Archive contains an absolute or platform-ambiguous path.");
        }
        String[] segments = raw.split("/", -1);
        StringBuilder normalized = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            String segment = segments[i];
            if (segment.isEmpty() && i == segments.length - 1) continue; // directory trailing slash
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw new IOException("Archive contains path traversal or an empty path segment.");
            }
            if (segment.indexOf(':') >= 0) throw new IOException("Archive path contains a colon.");
            if (normalized.length() > 0) normalized.append('/');
            normalized.append(segment);
        }
        if (normalized.length() == 0) throw new IOException("Archive path is empty.");
        return normalized.toString();
    }
}

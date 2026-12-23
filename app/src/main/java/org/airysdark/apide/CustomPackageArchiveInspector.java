package org.airysdark.apide;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Bounded, read-only inspection of a library ZIP. Never extracts files.
 * Rejects Unix symbolic links by inspecting central-directory external attributes.
 * ZIP64 and multi-disk archives are intentionally unsupported.
 */
public final class CustomPackageArchiveInspector {
    public static final long MAX_ARCHIVE_BYTES = 100L * 1024L * 1024L;
    public static final long MAX_EXPANDED_BYTES = 200L * 1024L * 1024L;
    public static final long MAX_ENTRY_BYTES = 50L * 1024L * 1024L;
    public static final int MAX_ENTRIES = 5000;

    private static final long EOCD_SIGNATURE = 0x06054b50L;
    private static final long CENTRAL_SIGNATURE = 0x02014b50L;
    private static final int MAX_EOCD_SEARCH = 22 + 65535;
    private static final int UNIX_HOST = 3;
    private static final int UNIX_TYPE_MASK = 0170000;
    private static final int UNIX_SYMLINK = 0120000;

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
            this.paths = Collections.unmodifiableSet(new HashSet<>(paths));
        }
    }

    /** Validates central-directory metadata and paths without writing files. */
    public static Report inspect(File archive) throws IOException {
        if (archive == null || !archive.isFile()) throw new IOException("Archive file is missing.");
        long archiveLength = archive.length();
        if (archiveLength <= 0 || archiveLength > MAX_ARCHIVE_BYTES) {
            throw new IOException("Archive size is outside the allowed 1–100 MiB range.");
        }

        int centralEntries = inspectCentralDirectory(archive);
        Set<String> paths = new HashSet<>();
        Map<String, Boolean> pathKinds = new HashMap<>();
        long expanded = 0;
        int entries = 0;
        int files = 0;

        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> enumeration = zip.entries();
            while (enumeration.hasMoreElements()) {
                ZipEntry entry = enumeration.nextElement();
                if (++entries > MAX_ENTRIES) throw new IOException("Archive contains too many entries.");
                String path = validatePath(entry.getName());
                boolean directory = entry.isDirectory();
                if (!paths.add(path)) throw new IOException("Archive contains duplicate path: " + path);
                pathKinds.put(path, directory);

                long size = entry.getSize();
                long compressed = entry.getCompressedSize();
                if (size < 0 || compressed < 0) throw new IOException("Archive entry has unknown size: " + path);
                if (size > MAX_ENTRY_BYTES) throw new IOException("Archive entry exceeds 50 MiB: " + path);
                if (expanded > MAX_EXPANDED_BYTES - size) {
                    throw new IOException("Archive expanded size exceeds 200 MiB.");
                }
                expanded += size;
                if (!directory) files++;
            }
        } catch (IllegalArgumentException e) {
            throw new IOException("Malformed ZIP archive.", e);
        }

        if (entries != centralEntries) throw new IOException("ZIP central-directory entry count mismatch.");
        if (entries == 0 || files == 0) throw new IOException("Archive contains no files.");
        validatePathConflicts(pathKinds);
        return new Report(entries, files, expanded, paths);
    }

    private static int inspectCentralDirectory(File archive) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(archive, "r")) {
            long length = file.length();
            long start = Math.max(0, length - MAX_EOCD_SEARCH);
            long eocd = -1;
            for (long pos = length - 22; pos >= start; pos--) {
                file.seek(pos);
                if (readU32(file) == EOCD_SIGNATURE) {
                    int commentLength;
                    file.seek(pos + 20);
                    commentLength = readU16(file);
                    if (pos + 22L + commentLength == length) {
                        eocd = pos;
                        break;
                    }
                }
            }
            if (eocd < 0) throw new IOException("ZIP end-of-central-directory record not found.");

            file.seek(eocd + 4);
            int diskNumber = readU16(file);
            int centralDisk = readU16(file);
            int entriesOnDisk = readU16(file);
            int totalEntries = readU16(file);
            long centralSize = readU32(file);
            long centralOffset = readU32(file);
            if (diskNumber != 0 || centralDisk != 0 || entriesOnDisk != totalEntries) {
                throw new IOException("Multi-disk ZIP archives are not supported.");
            }
            if (totalEntries == 0xffff || centralSize == 0xffffffffL || centralOffset == 0xffffffffL) {
                throw new IOException("ZIP64 archives are not supported by this installer.");
            }
            if (totalEntries > MAX_ENTRIES || centralOffset > length
                    || centralSize > length - centralOffset || centralOffset + centralSize > eocd) {
                throw new IOException("Invalid or excessive ZIP central directory.");
            }

            long cursor = centralOffset;
            long centralEnd = centralOffset + centralSize;
            for (int i = 0; i < totalEntries; i++) {
                if (cursor + 46 > centralEnd) throw new IOException("Truncated ZIP central directory.");
                file.seek(cursor);
                if (readU32(file) != CENTRAL_SIGNATURE) throw new IOException("Invalid ZIP central-directory entry.");
                int madeBy = readU16(file);
                file.seek(cursor + 28);
                int nameLength = readU16(file);
                int extraLength = readU16(file);
                int commentLength = readU16(file);
                int diskStart = readU16(file);
                file.seek(cursor + 38);
                long externalAttributes = readU32(file);
                long next = cursor + 46L + nameLength + extraLength + commentLength;
                if (diskStart != 0 || next > centralEnd) {
                    throw new IOException("Unsupported or malformed ZIP central-directory entry.");
                }
                int hostOs = (madeBy >>> 8) & 0xff;
                int unixMode = (int) ((externalAttributes >>> 16) & 0xffff);
                if (hostOs == UNIX_HOST && (unixMode & UNIX_TYPE_MASK) == UNIX_SYMLINK) {
                    throw new IOException("Archive contains a Unix symbolic link.");
                }
                cursor = next;
            }
            if (cursor != centralEnd) throw new IOException("ZIP central-directory size mismatch.");
            return totalEntries;
        }
    }

    private static int readU16(RandomAccessFile file) throws IOException {
        int a = file.read();
        int b = file.read();
        if ((a | b) < 0) throw new IOException("Unexpected end of ZIP file.");
        return a | (b << 8);
    }

    private static long readU32(RandomAccessFile file) throws IOException {
        long a = readU16(file);
        long b = readU16(file);
        return a | (b << 16);
    }

    private static void validatePathConflicts(Map<String, Boolean> kinds) throws IOException {
        for (Map.Entry<String, Boolean> entry : kinds.entrySet()) {
            String path = entry.getKey();
            boolean isDirectory = entry.getValue();
            if (!isDirectory && kinds.containsKey(path + "/")) {
                throw new IOException("Archive path conflicts with a directory: " + path);
            }
            int slash = path.indexOf('/');
            while (slash >= 0) {
                String parent = path.substring(0, slash);
                Boolean parentIsDirectory = kinds.get(parent);
                if (Boolean.FALSE.equals(parentIsDirectory)) {
                    throw new IOException("Archive file is used as a parent directory: " + parent);
                }
                slash = path.indexOf('/', slash + 1);
            }
        }
    }

    private static String validatePath(String raw) throws IOException {
        if (raw == null || raw.isEmpty() || raw.indexOf('\0') >= 0) {
            throw new IOException("Archive contains an empty or invalid path.");
        }
        if (raw.indexOf('\\') >= 0 || raw.startsWith("/") || raw.startsWith("\\")
                || raw.matches("^[A-Za-z]:.*")) {
            throw new IOException("Archive contains an absolute or platform-ambiguous path.");
        }
        boolean trailingSlash = raw.endsWith("/");
        String[] segments = raw.split("/", -1);
        StringBuilder normalized = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            String segment = segments[i];
            if (segment.isEmpty() && trailingSlash && i == segments.length - 1) continue;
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

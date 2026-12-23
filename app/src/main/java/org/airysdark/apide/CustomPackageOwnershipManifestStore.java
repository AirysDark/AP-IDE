package org.airysdark.apide;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Persists a package ownership manifest using a temporary file and atomic rename where supported.
 * The store never replaces an existing manifest.
 */
public final class CustomPackageOwnershipManifestStore {
    private CustomPackageOwnershipManifestStore() { }

    public static void writeNew(File manifestFile, String packageId, String version,
            List<CustomPackageActivationCoordinator.ActivatedFile> files) throws IOException {
        if (manifestFile == null || packageId == null || version == null || files == null || files.isEmpty()) {
            throw new IllegalArgumentException("Manifest path, package identity, and owned files are required.");
        }
        if (!packageId.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,159}")
                || !version.matches("[A-Za-z0-9][A-Za-z0-9.+_-]{0,159}")) {
            throw new IOException("Invalid package identity for ownership manifest.");
        }
        if (files.size() > 5000) throw new IOException("Ownership manifest contains too many files.");

        final byte[] data;
        try {
            JSONArray entries = new JSONArray();
            Set<String> paths = new HashSet<>();
            long total = 0;
            for (CustomPackageActivationCoordinator.ActivatedFile file : files) {
                if (file == null || file.relativePath == null || file.relativePath.isEmpty()
                        || file.relativePath.length() > 1024 || file.relativePath.startsWith("/")
                        || file.relativePath.indexOf('\\') >= 0 || file.relativePath.indexOf(':') >= 0
                        || file.relativePath.indexOf('\0') >= 0) {
                    throw new IOException("Ownership manifest contains a malformed relative path.");
                }
                for (String segment : file.relativePath.split("/", -1)) {
                    if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                        throw new IOException("Ownership manifest contains an unsafe path segment.");
                    }
                }
                if (!paths.add(file.relativePath.toLowerCase(Locale.ROOT))) {
                    throw new IOException("Ownership manifest contains duplicate or case-colliding paths.");
                }
                if (file.sizeBytes < 0 || file.sizeBytes > CustomPackageArchiveInspector.MAX_ENTRY_BYTES
                        || total > CustomPackageArchiveInspector.MAX_EXPANDED_BYTES - file.sizeBytes
                        || file.sha256 == null || !file.sha256.matches("(?i)[a-f0-9]{64}")) {
                    throw new IOException("Ownership manifest file metadata is outside permitted limits.");
                }
                total += file.sizeBytes;
                JSONObject entry = new JSONObject();
                entry.put("path", file.relativePath);
                entry.put("sizeBytes", file.sizeBytes);
                entry.put("sha256", file.sha256.toLowerCase(Locale.ROOT));
                entries.put(entry);
            }
            JSONObject root = new JSONObject();
            root.put("formatVersion", 1);
            root.put("packageId", packageId);
            root.put("version", version);
            root.put("files", entries);
            String json = root.toString() + "\n";
            CustomPackageFileOwnershipManifest.parse(json);
            data = json.getBytes(StandardCharsets.UTF_8);
        } catch (JSONException invalid) {
            throw new IOException("Could not create a valid ownership manifest.", invalid);
        }

        File absolute = manifestFile.getAbsoluteFile();
        File parent = absolute.getParentFile();
        if (parent == null) throw new IOException("Ownership manifest must have a parent directory.");
        ensureSafeDirectoryChain(parent);
        if (Files.isSymbolicLink(absolute.toPath()) || absolute.exists()) {
            throw new IOException("Refusing to replace a pre-existing ownership manifest.");
        }

        File temporary = File.createTempFile(".apide-ownership-", ".tmp", parent);
        boolean moved = false;
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(data);
                output.getFD().sync();
            }
            if (Files.isSymbolicLink(absolute.toPath()) || absolute.exists()) {
                throw new IOException("Ownership manifest appeared during write.");
            }
            try {
                Files.move(temporary.toPath(), absolute.toPath(), StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                if (absolute.exists() || Files.isSymbolicLink(absolute.toPath())) {
                    throw new IOException("Ownership manifest appeared before finalization.");
                }
                Files.move(temporary.toPath(), absolute.toPath());
            }
            moved = true;
        } finally {
            if (!moved) Files.deleteIfExists(temporary.toPath());
        }
    }

    private static void ensureSafeDirectoryChain(File directory) throws IOException {
        File cursor = directory.getAbsoluteFile();
        while (cursor != null) {
            if (Files.isSymbolicLink(cursor.toPath())) {
                throw new IOException("Ownership manifest directory path contains a symbolic link.");
            }
            cursor = cursor.getParentFile();
        }
        if (!directory.getCanonicalFile().isDirectory()) {
            throw new IOException("Ownership manifest parent is not a directory.");
        }
    }
}

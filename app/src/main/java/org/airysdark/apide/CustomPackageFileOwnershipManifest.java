package org.airysdark.apide;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Read-only ownership manifest for files belonging to one installed package version.
 * It describes ownership; it never writes, deletes, or activates files.
 */
public final class CustomPackageFileOwnershipManifest {
    public static final class OwnedFile {
        public final String relativePath;
        public final long sizeBytes;
        public final String sha256;

        private OwnedFile(String relativePath, long sizeBytes, String sha256) {
            this.relativePath = relativePath;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256;
        }
    }

    public final String packageId;
    public final String version;
    public final List<OwnedFile> files;

    private CustomPackageFileOwnershipManifest(String packageId, String version, List<OwnedFile> files) {
        this.packageId = packageId;
        this.version = version;
        this.files = Collections.unmodifiableList(new ArrayList<>(files));
    }

    public static CustomPackageFileOwnershipManifest parse(String json) throws JSONException {
        if (json == null || json.length() > 1024 * 1024) {
            throw new JSONException("Ownership manifest is missing or exceeds 1 MiB.");
        }
        JSONObject root = new JSONObject(json);
        String packageId = root.optString("packageId", "");
        String version = root.optString("version", "");
        if (!packageId.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,159}")) {
            throw new JSONException("Invalid package ID.");
        }
        if (!version.matches("[A-Za-z0-9][A-Za-z0-9.+_-]{0,159}")) {
            throw new JSONException("Invalid package version.");
        }
        JSONArray array = root.optJSONArray("files");
        if (array == null || array.length() < 1 || array.length() > 5000) {
            throw new JSONException("Ownership manifest must list 1 to 5000 files.");
        }
        List<OwnedFile> files = new ArrayList<>();
        Set<String> paths = new HashSet<>();
        long total = 0;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) throw new JSONException("File entry must be an object.");
            String path = item.optString("path", "");
            validateRelativePath(path);
            if (!paths.add(path.toLowerCase(Locale.ROOT))) {
                throw new JSONException("Duplicate or case-colliding owned path.");
            }
            long size = item.optLong("sizeBytes", -1);
            if (size < 0 || size > CustomPackageArchiveInspector.MAX_ENTRY_BYTES) {
                throw new JSONException("Owned file size is outside the permitted range.");
            }
            if (Long.MAX_VALUE - total < size) throw new JSONException("Owned file size overflow.");
            total += size;
            if (total > CustomPackageArchiveInspector.MAX_TOTAL_EXPANDED_BYTES) {
                throw new JSONException("Total owned file size exceeds the permitted limit.");
            }
            String digest = item.optString("sha256", "");
            if (!digest.matches("(?i)[a-f0-9]{64}")) {
                throw new JSONException("Owned file SHA-256 is invalid.");
            }
            files.add(new OwnedFile(path, size, digest.toLowerCase(Locale.ROOT)));
        }
        return new CustomPackageFileOwnershipManifest(packageId, version, files);
    }

    /** Resolve a listed relative path only if canonical resolution remains under the package root. */
    public File resolveOwnedFile(File packageRoot, OwnedFile ownedFile) throws IOException {
        if (packageRoot == null || ownedFile == null || !files.contains(ownedFile)) {
            throw new IllegalArgumentException("Package root and a manifest-owned file are required.");
        }
        File canonicalRoot = packageRoot.getCanonicalFile();
        File candidate = new File(canonicalRoot, ownedFile.relativePath).getCanonicalFile();
        String prefix = canonicalRoot.getPath() + File.separator;
        if (!candidate.getPath().startsWith(prefix)) {
            throw new IOException("Owned path escapes the package directory.");
        }
        return candidate;
    }

    private static void validateRelativePath(String path) throws JSONException {
        if (path.isEmpty() || path.length() > 1024 || path.startsWith("/")
                || path.indexOf('\\\\') >= 0 || path.indexOf(':') >= 0
                || path.indexOf('\0') >= 0) {
            throw new JSONException("Owned file path is absolute or malformed.");
        }
        String[] segments = path.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw new JSONException("Owned file path contains an unsafe segment.");
            }
        }
    }
}

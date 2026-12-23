package org.airysdark.apide;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Strict parser for AP-IDE custom board-support package manifests.
 *
 * Parsing only validates metadata. It does not download, extract, install, or execute
 * package contents. All remote artifact URLs must use HTTPS.
 */
public final class CustomBoardPackageManifest {
    public static final int SUPPORTED_SCHEMA_VERSION = 1;
    public static final long MAX_ARTIFACT_BYTES = 100L * 1024L * 1024L;
    public static final long MAX_TOTAL_ARTIFACT_BYTES = 200L * 1024L * 1024L;
    public static final int MAX_ARTIFACTS = 32;
    public static final int MAX_TARGETS = 32;
    public static final int MAX_FEATURES_PER_TARGET = 64;

    private static final Pattern IDENTIFIER =
            Pattern.compile("[a-z0-9][a-z0-9._-]{2,127}");
    private static final Pattern TOKEN =
            Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");
    private static final Pattern VERSION =
            Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+(?:[-+][0-9A-Za-z.-]+)?");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-fA-F]{64}");

    public final int schemaVersion;
    public final String packageId;
    public final String displayName;
    public final String version;
    public final String packageType;
    public final List<Target> targets;
    public final List<Artifact> artifacts;
    public final String minimumApIdeVersion;
    public final String license;

    private CustomBoardPackageManifest(int schemaVersion, String packageId, String displayName,
            String version, String packageType, List<Target> targets, List<Artifact> artifacts,
            String minimumApIdeVersion, String license) {
        this.schemaVersion = schemaVersion;
        this.packageId = packageId;
        this.displayName = displayName;
        this.version = version;
        this.packageType = packageType;
        this.targets = Collections.unmodifiableList(new ArrayList<>(targets));
        this.artifacts = Collections.unmodifiableList(new ArrayList<>(artifacts));
        this.minimumApIdeVersion = minimumApIdeVersion;
        this.license = license;
    }

    public static final class Target {
        public final String boardId;
        public final List<String> features;

        private Target(String boardId, List<String> features) {
            this.boardId = boardId;
            this.features = Collections.unmodifiableList(new ArrayList<>(features));
        }
    }

    public static final class Artifact {
        public final String id;
        public final String kind;
        public final String url;
        public final String sha256;
        public final long sizeBytes;

        private Artifact(String id, String kind, String url, String sha256, long sizeBytes) {
            this.id = id;
            this.kind = kind;
            this.url = url;
            this.sha256 = sha256.toLowerCase(Locale.ROOT);
            this.sizeBytes = sizeBytes;
        }

        /** Creates a validated artifact descriptor from official Arduino library-index metadata. */
        public static Artifact forArduinoLibrary(String id, String url, String sha256, long sizeBytes)
                throws JSONException {
            if (id == null || !IDENTIFIER.matcher(id).matches()) {
                throw new JSONException("Invalid Arduino library artifact ID.");
            }
            if (sizeBytes <= 0 || sizeBytes > MAX_ARTIFACT_BYTES) {
                throw new JSONException("Arduino library archive size is outside the allowed range.");
            }
            if (sha256 == null || !SHA256.matcher(sha256).matches()) {
                throw new JSONException("Arduino library archive requires a valid SHA-256 digest.");
            }
            validateHttpsUrl(url);
            return new Artifact(id, "arduino-library-archive", url, sha256, sizeBytes);
        }
    }

    /** Parse and validate a manifest, throwing JSONException with a user-readable reason. */
    public static CustomBoardPackageManifest parse(String json) throws JSONException {
        if (json == null || json.trim().isEmpty()) {
            throw new JSONException("Manifest is empty.");
        }
        if (json.length() > 1024 * 1024) {
            throw new JSONException("Manifest exceeds the 1 MiB limit.");
        }

        JSONObject root = new JSONObject(json);
        int schema = requiredInt(root, "schemaVersion");
        if (schema != SUPPORTED_SCHEMA_VERSION) {
            throw new JSONException("Unsupported schemaVersion: " + schema);
        }

        String packageId = requiredString(root, "packageId");
        if (!IDENTIFIER.matcher(packageId).matches()) {
            throw new JSONException("packageId must be a 3–128 character lowercase identifier.");
        }
        String displayName = requiredString(root, "displayName");
        if (displayName.length() > 160) throw new JSONException("displayName is too long.");

        String version = requiredString(root, "version");
        requireVersion(version, "version");
        String packageType = requiredString(root, "packageType");
        if (!"ap-ide-board-support".equals(packageType)) {
            throw new JSONException("Unsupported packageType: " + packageType);
        }

        String minimumVersion = requiredString(root, "minimumApIdeVersion");
        requireVersion(minimumVersion, "minimumApIdeVersion");
        String license = requiredString(root, "license");
        if (license.length() > 200) throw new JSONException("license field is too long.");

        JSONArray targetArray = requiredArray(root, "targets");
        if (targetArray.length() == 0 || targetArray.length() > MAX_TARGETS) {
            throw new JSONException("targets must contain 1–" + MAX_TARGETS + " entries.");
        }
        List<Target> targets = new ArrayList<>();
        for (int i = 0; i < targetArray.length(); i++) {
            JSONObject target = objectAt(targetArray, i, "target");
            String boardId = requiredString(target, "boardId");
            if (!IDENTIFIER.matcher(boardId).matches()) {
                throw new JSONException("Invalid boardId at target index " + i + ".");
            }
            JSONArray featureArray = requiredArray(target, "features");
            if (featureArray.length() > MAX_FEATURES_PER_TARGET) {
                throw new JSONException("Too many features for target " + boardId + ".");
            }
            List<String> features = new ArrayList<>();
            for (int j = 0; j < featureArray.length(); j++) {
                Object value = featureArray.opt(j);
                if (!(value instanceof String)) {
                    throw new JSONException("Feature entries must be strings.");
                }
                String feature = ((String) value).trim();
                if (!TOKEN.matcher(feature).matches()) {
                    throw new JSONException("Invalid feature identifier: " + feature);
                }
                if (features.contains(feature)) {
                    throw new JSONException("Duplicate feature " + feature + " for " + boardId + ".");
                }
                features.add(feature);
            }
            targets.add(new Target(boardId, features));
        }

        JSONArray artifactArray = requiredArray(root, "artifacts");
        if (artifactArray.length() == 0 || artifactArray.length() > MAX_ARTIFACTS) {
            throw new JSONException("artifacts must contain 1–" + MAX_ARTIFACTS + " entries.");
        }
        List<Artifact> artifacts = new ArrayList<>();
        long totalBytes = 0;
        for (int i = 0; i < artifactArray.length(); i++) {
            JSONObject item = objectAt(artifactArray, i, "artifact");
            String id = requiredString(item, "id");
            if (!IDENTIFIER.matcher(id).matches()) {
                throw new JSONException("Invalid artifact id at index " + i + ".");
            }
            for (Artifact existing : artifacts) {
                if (existing.id.equals(id)) throw new JSONException("Duplicate artifact id: " + id);
            }

            String kind = requiredString(item, "kind");
            if (!"arduino-library-archive".equals(kind)) {
                throw new JSONException("Unsupported artifact kind: " + kind);
            }
            String url = requiredString(item, "url");
            validateHttpsUrl(url);

            String digest = requiredString(item, "sha256");
            if (!SHA256.matcher(digest).matches()) {
                throw new JSONException("Artifact " + id + " must have a 64-character SHA-256 digest.");
            }

            long size = requiredLong(item, "sizeBytes");
            if (size <= 0 || size > MAX_ARTIFACT_BYTES) {
                throw new JSONException("Artifact " + id + " must be between 1 byte and 100 MiB.");
            }
            if (totalBytes > MAX_TOTAL_ARTIFACT_BYTES - size) {
                throw new JSONException("Combined artifact size exceeds 200 MiB.");
            }
            totalBytes += size;
            artifacts.add(new Artifact(id, kind, url, digest, size));
        }

        return new CustomBoardPackageManifest(schema, packageId, displayName, version, packageType,
                targets, artifacts, minimumVersion, license);
    }

    private static void validateHttpsUrl(String value) throws JSONException {
        try {
            URI uri = URI.create(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getFragment() != null) {
                throw new JSONException("Artifact URL must be HTTPS, include a host, and contain no credentials or fragment.");
            }
        } catch (IllegalArgumentException e) {
            throw new JSONException("Invalid artifact URL.");
        }
    }

    private static void requireVersion(String value, String field) throws JSONException {
        if (!VERSION.matcher(value).matches()) {
            throw new JSONException(field + " must use a numeric major.minor.patch version.");
        }
    }

    private static String requiredString(JSONObject object, String key) throws JSONException {
        Object value = object.opt(key);
        if (!(value instanceof String) || ((String) value).trim().isEmpty()) {
            throw new JSONException("Missing or invalid string field: " + key);
        }
        return ((String) value).trim();
    }

    private static int requiredInt(JSONObject object, String key) throws JSONException {
        long value = requiredLong(object, key);
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new JSONException("Integer field out of range: " + key);
        }
        return (int) value;
    }

    private static long requiredLong(JSONObject object, String key) throws JSONException {
        Object value = object.opt(key);
        if (!(value instanceof Number)) throw new JSONException("Missing or invalid numeric field: " + key);
        double number = ((Number) value).doubleValue();
        long result = ((Number) value).longValue();
        if (!Double.isFinite(number) || number != result) {
            throw new JSONException("Field must be a whole number: " + key);
        }
        return result;
    }

    private static JSONArray requiredArray(JSONObject object, String key) throws JSONException {
        Object value = object.opt(key);
        if (!(value instanceof JSONArray)) throw new JSONException("Missing or invalid array field: " + key);
        return (JSONArray) value;
    }

    private static JSONObject objectAt(JSONArray array, int index, String label) throws JSONException {
        Object value = array.opt(index);
        if (!(value instanceof JSONObject)) throw new JSONException("Invalid " + label + " at index " + index + ".");
        return (JSONObject) value;
    }
}

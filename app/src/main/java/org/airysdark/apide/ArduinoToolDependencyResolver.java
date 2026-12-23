package org.airysdark.apide;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Resolves a platform's exact toolsDependencies against downloaded Arduino package-index JSON.
 * This class only plans downloads; it never downloads, extracts, installs, or executes tools.
 */
public final class ArduinoToolDependencyResolver {
    public static final int MAX_TOOL_VERSIONS = 5000;

    public static final class ToolArtifact {
        public final String packageId;
        public final String name;
        public final String version;
        public final String host;
        public final String url;
        public final String checksum;
        public final long sizeBytes;
        public final String archiveFileName;

        private ToolArtifact(String packageId, String name, String version, String host,
                String url, String checksum, long sizeBytes, String archiveFileName) {
            this.packageId = packageId;
            this.name = name;
            this.version = version;
            this.host = host;
            this.url = url;
            this.checksum = checksum;
            this.sizeBytes = sizeBytes;
            this.archiveFileName = archiveFileName;
        }

        public String key() {
            return packageId + ":" + name + "@" + version + "[" + host + "]";
        }

        public boolean hasSafeDownloadMetadata() {
            if (sizeBytes <= 0 || checksum == null
                    || !checksum.matches("(?i)SHA-256:[0-9a-f]{64}")) return false;
            try {
                URI uri = URI.create(url);
                return "https".equalsIgnoreCase(uri.getScheme())
                        && uri.getHost() != null && !uri.getHost().isEmpty()
                        && uri.getUserInfo() == null && uri.getFragment() == null;
            } catch (RuntimeException invalid) {
                return false;
            }
        }
    }

    public static final class Resolution {
        public final List<ToolArtifact> resolved;
        public final List<String> unresolved;

        private Resolution(List<ToolArtifact> resolved, List<String> unresolved) {
            this.resolved = Collections.unmodifiableList(new ArrayList<>(resolved));
            this.unresolved = Collections.unmodifiableList(new ArrayList<>(unresolved));
        }

        public boolean isComplete() {
            if (!unresolved.isEmpty()) return false;
            for (ToolArtifact artifact : resolved) {
                if (!artifact.hasSafeDownloadMetadata()) return false;
            }
            return true;
        }

        public String summary() {
            StringBuilder out = new StringBuilder("Resolved tools: ")
                    .append(resolved.size()).append("\nUnresolved requirements: ")
                    .append(unresolved.size());
            for (ToolArtifact artifact : resolved) {
                out.append("\n• ").append(artifact.name).append(" ").append(artifact.version)
                        .append(" — ").append(artifact.host).append(" — ")
                        .append(artifact.hasSafeDownloadMetadata() ? "download metadata valid"
                                : "metadata incomplete or unsafe");
            }
            for (String missing : unresolved) out.append("\n• Missing: ").append(missing);
            if (isComplete()) out.append("\nAll declared tool requirements have exact, validated metadata.");
            else out.append("\nNot installable yet: resolve every missing requirement and validate all metadata.");
            return out.toString();
        }
    }

    private ArduinoToolDependencyResolver() { }

    /** Resolve exact package/name/version and exact host. Host aliases are deliberately not guessed. */
    public static Resolution resolve(ArduinoPlatformCatalog.PlatformVersion platform,
            List<String> documents, String host) throws JSONException {
        if (platform == null || documents == null || host == null || host.trim().isEmpty()) {
            throw new IllegalArgumentException("Platform, package indexes and target host are required.");
        }
        List<ToolArtifact> available = new ArrayList<>();
        int count = 0;
        for (String document : documents) {
            JSONObject root = new JSONObject(document);
            JSONArray packages = root.optJSONArray("packages");
            if (packages == null) throw new JSONException("Package index is missing its packages array.");
            for (int i = 0; i < packages.length(); i++) {
                JSONObject pack = packages.optJSONObject(i);
                if (pack == null) continue;
                String packageId = clean(pack.optString("name", ""));
                JSONArray tools = pack.optJSONArray("tools");
                if (tools == null) continue;
                for (int j = 0; j < tools.length(); j++) {
                    JSONObject tool = tools.optJSONObject(j);
                    if (tool == null) continue;
                    String name = clean(tool.optString("name", ""));
                    String version = clean(tool.optString("version", ""));
                    JSONArray systems = tool.optJSONArray("systems");
                    if (name.isEmpty() || version.isEmpty() || systems == null) continue;
                    for (int k = 0; k < systems.length(); k++) {
                        JSONObject system = systems.optJSONObject(k);
                        if (system == null || !host.equals(clean(system.optString("host", "")))) continue;
                        available.add(new ToolArtifact(packageId, name, version, host,
                                clean(system.optString("url", "")),
                                clean(system.optString("checksum", "")),
                                system.optLong("size", -1L),
                                clean(system.optString("archiveFileName", ""))));
                        if (++count > MAX_TOOL_VERSIONS) {
                            throw new JSONException("Tool catalogue exceeds safety limit.");
                        }
                    }
                }
            }
        }

        List<ToolArtifact> resolved = new ArrayList<>();
        List<String> unresolved = new ArrayList<>();
        for (ArduinoPlatformCatalog.ToolDependency dependency : platform.toolDependencies) {
            List<ToolArtifact> matches = new ArrayList<>();
            for (ToolArtifact candidate : available) {
                if (dependency.packageId.equals(candidate.packageId)
                        && dependency.name.equals(candidate.name)
                        && dependency.version.equals(candidate.version)) matches.add(candidate);
            }
            if (matches.size() != 1) {
                unresolved.add(dependency.key() + (matches.isEmpty()
                        ? " (no exact tool version for host " + host + ")"
                        : " (ambiguous matching entries: " + matches.size() + ")"));
            } else {
                resolved.add(matches.get(0));
            }
        }
        return new Resolution(resolved, unresolved);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}

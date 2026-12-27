package org.airysdark.apide;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Structured, bounded view of installable platform versions in Arduino package indexes. */
public final class ArduinoPlatformCatalog {
    public static final int MAX_PLATFORM_VERSIONS = 5000;

    public static final class ToolDependency {
        public final String packageId;
        public final String name;
        public final String version;

        private ToolDependency(String packageId, String name, String version) {
            this.packageId = packageId;
            this.name = name;
            this.version = version;
        }

        public String key() {
            return packageId + ":" + name + "@" + version;
        }

        @Override public String toString() {
            return name + " " + version + " (" + packageId + ")";
        }
    }

    public static final class PlatformVersion {
        public final String packageName;
        public final String packageId;
        public final String maintainer;
        public final String name;
        public final String version;
        public final String architecture;
        public final String url;
        public final String checksum;
        public final long sizeBytes;
        public final List<String> boards;
        public final List<ToolDependency> toolDependencies;

        private PlatformVersion(String packageName, String packageId, String maintainer,
                String name, String version, String architecture, String url, String checksum,
                long sizeBytes, List<String> boards, List<ToolDependency> toolDependencies) {
            this.packageName = packageName;
            this.packageId = packageId;
            this.maintainer = maintainer;
            this.name = name;
            this.version = version;
            this.architecture = architecture;
            this.url = url;
            this.checksum = checksum;
            this.sizeBytes = sizeBytes;
            this.boards = Collections.unmodifiableList(new ArrayList<>(boards));
            this.toolDependencies = Collections.unmodifiableList(new ArrayList<>(toolDependencies));
        }

        public String selectionKey() {
            return packageId + "|" + name + "|" + version + "|" + architecture;
        }

        public String label() {
            StringBuilder out = new StringBuilder(packageName).append(" — ").append(name)
                    .append(" ").append(version);
            if (!architecture.isEmpty()) out.append(" [").append(architecture).append("]");
            if (!boards.isEmpty()) out.append("\nBoards: ").append(joinBoards(boards, 4));
            out.append("\nTool dependencies: ").append(toolDependencies.size());
            if (url.isEmpty()) out.append("\nNo platform archive URL in index");
            else out.append("\nArchive: ").append(humanSize(sizeBytes));
            return out.toString();
        }
    }

    private ArduinoPlatformCatalog() { }

    public static List<PlatformVersion> parse(List<String> documents) throws JSONException {
        List<PlatformVersion> result = new ArrayList<>();
        for (String document : documents) {
            JSONObject root = new JSONObject(document);
            JSONArray packages = root.optJSONArray("packages");
            if (packages == null) throw new JSONException("Package index is missing its packages array.");
            for (int i = 0; i < packages.length(); i++) {
                JSONObject pack = packages.optJSONObject(i);
                if (pack == null) continue;
                String packageName = clean(pack.optString("name", ""));
                String packageId = clean(pack.optString("name", "")).toLowerCase(Locale.ROOT);
                String maintainer = clean(pack.optString("maintainer", ""));
                JSONArray platforms = pack.optJSONArray("platforms");
                if (platforms == null) continue;
                for (int j = 0; j < platforms.length(); j++) {
                    JSONObject platform = platforms.optJSONObject(j);
                    if (platform == null) continue;
                    String name = clean(platform.optString("name", ""));
                    String version = clean(platform.optString("version", ""));
                    String architecture = clean(platform.optString("architecture", ""));
                    if (packageName.isEmpty() || name.isEmpty() || version.isEmpty()) continue;
                    String url = clean(platform.optString("url", ""));
                    String checksum = clean(platform.optString("checksum", ""));
                    long size = platform.optLong("size", -1L);
                    List<String> boards = new ArrayList<>();
                    JSONArray boardArray = platform.optJSONArray("boards");
                    if (boardArray != null) {
                        for (int k = 0; k < boardArray.length() && boards.size() < 64; k++) {
                            JSONObject board = boardArray.optJSONObject(k);
                            if (board == null) continue;
                            String boardName = clean(board.optString("name", ""));
                            if (!boardName.isEmpty() && !boards.contains(boardName)) boards.add(boardName);
                        }
                    }
                    List<ToolDependency> dependencies = new ArrayList<>();
                    JSONArray dependencyArray = platform.optJSONArray("toolsDependencies");
                    if (dependencyArray != null) {
                        for (int k = 0; k < dependencyArray.length() && dependencies.size() < 128; k++) {
                            JSONObject dependency = dependencyArray.optJSONObject(k);
                            if (dependency == null) continue;
                            String dependencyPackage = clean(dependency.optString("packager", ""));
                            String dependencyName = clean(dependency.optString("name", ""));
                            String dependencyVersion = clean(dependency.optString("version", ""));
                            if (!dependencyPackage.isEmpty() && !dependencyName.isEmpty()
                                    && !dependencyVersion.isEmpty()) {
                                dependencies.add(new ToolDependency(dependencyPackage,
                                        dependencyName, dependencyVersion));
                            }
                        }
                    }
                    result.add(new PlatformVersion(packageName, packageId, maintainer, name,
                            version, architecture, url, checksum, size, boards, dependencies));
                    if (result.size() > MAX_PLATFORM_VERSIONS) {
                        throw new JSONException("Package catalogue exceeds the "
                                + MAX_PLATFORM_VERSIONS + " platform-version safety limit.");
                    }
                }
            }
        }
        if (result.isEmpty()) throw new JSONException("No platform versions were found in the indexes.");
        return Collections.unmodifiableList(result);
    }

    /** Collect unique board names published by the configured package indexes. */
    public static List<String> publishedBoardNames(List<String> documents) throws JSONException {
        List<PlatformVersion> platforms = parse(documents);
        java.util.TreeMap<String, String> names = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (PlatformVersion platform : platforms) {
            for (String board : platform.boards) {
                String value = clean(board);
                if (!value.isEmpty() && !names.containsKey(value)) names.put(value, value);
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(names.values()));
    }

    /** Return true only when the index includes an HTTPS archive and a SHA-256 checksum. */
    public static boolean isInstallMetadataComplete(PlatformVersion platform) {
        return platform != null && ArduinoArtifactMetadata.isValid(
                platform.url, platform.checksum, platform.sizeBytes);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static String joinBoards(List<String> boards, int limit) {
        StringBuilder out = new StringBuilder();
        int count = Math.min(boards.size(), limit);
        for (int i = 0; i < count; i++) {
            if (i > 0) out.append(", ");
            out.append(boards.get(i));
        }
        if (boards.size() > count) out.append(", …");
        return out.toString();
    }

    private static String humanSize(long bytes) {
        if (bytes <= 0) return "size unavailable";
        if (bytes < 1024L * 1024L) return (bytes / 1024L) + " KiB";
        return String.format(Locale.ROOT, "%.1f MiB", bytes / (1024.0 * 1024.0));
    }
}

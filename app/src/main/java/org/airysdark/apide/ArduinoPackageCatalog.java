package org.airysdark.apide;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Merges package-index JSON documents without conflating distinct platform versions. */
public final class ArduinoPackageCatalog {
    private ArduinoPackageCatalog() { }

    public static String mergeAndSummarize(List<String> documents) throws JSONException {
        Map<String, PackageEntry> packages = new LinkedHashMap<>();
        int duplicatePackages = 0;
        int duplicatePlatforms = 0;
        int validIndexes = 0;

        for (String document : documents) {
            JSONObject root = new JSONObject(document);
            JSONArray entries = root.optJSONArray("packages");
            if (entries == null) throw new JSONException("Missing 'packages' array");
            validIndexes++;
            for (int i = 0; i < entries.length(); i++) {
                JSONObject item = entries.optJSONObject(i);
                if (item == null) continue;
                String name = item.optString("name", "").trim();
                if (name.isEmpty()) continue;

                PackageEntry target = packages.get(name);
                if (target == null) {
                    target = new PackageEntry(name, item.optString("maintainer", "").trim());
                    packages.put(name, target);
                } else {
                    duplicatePackages++;
                    if (target.maintainer.isEmpty()) {
                        target.maintainer = item.optString("maintainer", "").trim();
                    }
                }

                JSONArray platforms = item.optJSONArray("platforms");
                if (platforms == null) continue;
                for (int j = 0; j < platforms.length(); j++) {
                    JSONObject platform = platforms.optJSONObject(j);
                    if (platform == null) continue;
                    String platformName = platform.optString("name", "").trim();
                    String version = platform.optString("version", "").trim();
                    String architecture = platform.optString("architecture", "").trim();
                    String key = platformName.length() + ":" + platformName + version.length() + ":" + version\n                            + architecture.length() + ":" + architecture;
                    if (target.platforms.containsKey(key)) {
                        duplicatePlatforms++;
                    } else {
                        target.platforms.put(key, new PlatformEntry(platformName, version, architecture,
                                platform.optJSONArray("boards")));
                    }
                }
            }
        }

        if (packages.isEmpty()) throw new JSONException("No valid packages found across the indexes");
        StringBuilder out = new StringBuilder();
        out.append("Indexes merged: ").append(validIndexes).append("\n")
                .append("Unique packages: ").append(packages.size()).append("\n");
        int platformTotal = 0;
        for (PackageEntry entry : packages.values()) platformTotal += entry.platforms.size();
        out.append("Unique platform versions: ").append(platformTotal).append("\n")
                .append("Duplicate package entries: ").append(duplicatePackages).append("\n")
                .append("Duplicate platform entries: ").append(duplicatePlatforms).append("\n\n");

        int shownPlatforms = 0;
        final int maxPlatforms = 100;
        for (PackageEntry entry : packages.values()) {
            out.append("• ").append(entry.name);
            if (!entry.maintainer.isEmpty()) out.append(" — ").append(entry.maintainer);
            out.append("\n");
            for (PlatformEntry platform : entry.platforms.values()) {
                if (shownPlatforms >= maxPlatforms) continue;
                out.append("  - ").append(platform.name.isEmpty() ? "(unnamed platform)" : platform.name);
                if (!platform.version.isEmpty()) out.append(" · ").append(platform.version);
                if (!platform.architecture.isEmpty()) out.append(" · ").append(platform.architecture);
                if (platform.boards != null && platform.boards.length() > 0) {
                    out.append("\n    Boards: ");
                    int count = Math.min(platform.boards.length(), 8);
                    for (int i = 0; i < count; i++) {
                        JSONObject board = platform.boards.optJSONObject(i);
                        if (i > 0) out.append(", ");
                        out.append(board == null ? "(unnamed)" : board.optString("name", "(unnamed)"));
                    }
                    if (platform.boards.length() > count) out.append(", …");
                }
                out.append("\n");
                shownPlatforms++;
            }
        }
        if (platformTotal > shownPlatforms) {
            out.append("\nShowing ").append(shownPlatforms).append(" of ")
                    .append(platformTotal).append(" unique platform versions.");
        }
        return out.toString();
    }

    private static final class PackageEntry {
        final String name;
        String maintainer;
        final Map<String, PlatformEntry> platforms = new LinkedHashMap<>();
        PackageEntry(String name, String maintainer) {
            this.name = name;
            this.maintainer = maintainer;
        }
    }

    private static final class PlatformEntry {
        final String name;
        final String version;
        final String architecture;
        final JSONArray boards;
        PlatformEntry(String name, String version, String architecture, JSONArray boards) {
            this.name = name;
            this.version = version;
            this.architecture = architecture;
            this.boards = boards;
        }
    }
}

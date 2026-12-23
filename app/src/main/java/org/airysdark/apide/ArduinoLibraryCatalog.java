package org.airysdark.apide;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Bounded parser for Arduino library_index.json documents. */
public final class ArduinoLibraryCatalog {
    public static final int MAX_LIBRARY_VERSIONS = 10000;
    public static final int MAX_DEPENDENCIES_PER_VERSION = 128;

    public static final class Dependency {
        public final String name;
        public final String version;
        private Dependency(String name, String version) {
            this.name = name;
            this.version = version;
        }
        @Override public String toString() {
            return version.isEmpty() ? name : name + " " + version;
        }
    }

    public static final class LibraryVersion {
        public final String name;
        public final String version;
        public final String author;
        public final String maintainer;
        public final String sentence;
        public final String architectures;
        public final String url;
        public final String checksum;
        public final long sizeBytes;
        public final List<Dependency> dependencies;

        private LibraryVersion(String name, String version, String author, String maintainer,
                String sentence, String architectures, String url, String checksum, long sizeBytes,
                List<Dependency> dependencies) {
            this.name = name;
            this.version = version;
            this.author = author;
            this.maintainer = maintainer;
            this.sentence = sentence;
            this.architectures = architectures;
            this.url = url;
            this.checksum = checksum;
            this.sizeBytes = sizeBytes;
            this.dependencies = Collections.unmodifiableList(new ArrayList<>(dependencies));
        }

        public String key() { return name + "@" + version; }

        public String label() {
            StringBuilder out = new StringBuilder(name).append(" ").append(version);
            if (!sentence.isEmpty()) out.append("\n").append(sentence);
            out.append("\nArchive: ").append(sizeBytes > 0 ? sizeBytes + " bytes" : "size unavailable");
            out.append("\nDependencies: ").append(dependencies.size());
            return out.toString();
        }

        public boolean hasVerifiedArchiveMetadata() {
            return ArduinoArtifactMetadata.isValid(url, checksum, sizeBytes);
        }
    }

    private ArduinoLibraryCatalog() { }

    public static List<LibraryVersion> parse(List<String> documents) throws JSONException {
        if (documents == null || documents.isEmpty()) throw new JSONException("No library indexes were supplied.");
        List<LibraryVersion> versions = new ArrayList<>();
        for (String document : documents) {
            JSONObject root = new JSONObject(document);
            JSONArray libraries = root.optJSONArray("libraries");
            if (libraries == null) throw new JSONException("Library index is missing its libraries array.");
            for (int i = 0; i < libraries.length(); i++) {
                JSONObject item = libraries.optJSONObject(i);
                if (item == null) continue;
                String name = clean(item.optString("name", ""));
                String version = clean(item.optString("version", ""));
                if (name.isEmpty() || version.isEmpty()) continue;
                List<Dependency> dependencies = new ArrayList<>();
                JSONArray deps = item.optJSONArray("dependencies");
                if (deps != null) {
                    for (int k = 0; k < deps.length() && dependencies.size() < MAX_DEPENDENCIES_PER_VERSION; k++) {
                        JSONObject dep = deps.optJSONObject(k);
                        if (dep == null) continue;
                        String depName = clean(dep.optString("name", ""));
                        String depVersion = clean(dep.optString("version", ""));
                        if (!depName.isEmpty()) dependencies.add(new Dependency(depName, depVersion));
                    }
                }
                versions.add(new LibraryVersion(name, version,
                        clean(item.optString("author", "")),
                        clean(item.optString("maintainer", "")),
                        clean(item.optString("sentence", "")),
                        clean(item.optString("architectures", "")),
                        clean(item.optString("url", "")),
                        clean(item.optString("checksum", "")),
                        item.optLong("size", -1L), dependencies));
                if (versions.size() > MAX_LIBRARY_VERSIONS) {
                    throw new JSONException("Library index exceeds the " + MAX_LIBRARY_VERSIONS
                            + " library-version safety limit.");
                }
            }
        }
        if (versions.isEmpty()) throw new JSONException("No usable library versions were found.");
        return Collections.unmodifiableList(versions);
    }

    public static List<LibraryVersion> findVersions(List<LibraryVersion> catalog, String query) {
        String needle = query == null ? "" : query.trim().toLowerCase(java.util.Locale.ROOT);
        List<LibraryVersion> matches = new ArrayList<>();
        if (catalog == null) return Collections.unmodifiableList(matches);
        for (LibraryVersion version : catalog) {
            if (needle.isEmpty() || version.name.toLowerCase(java.util.Locale.ROOT).contains(needle)
                    || version.sentence.toLowerCase(java.util.Locale.ROOT).contains(needle)) {
                matches.add(version);
            }
        }
        return Collections.unmodifiableList(matches);
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}

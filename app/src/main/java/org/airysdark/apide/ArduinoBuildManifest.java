package org.airysdark.apide;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Deterministic identity for the current build inputs.
 *
 * This is metadata only: it does not compile, resolve dependencies, or prove that the selected
 * core/toolchain is executable. Callers must only label a manifest complete when they have
 * supplied all inputs that the build actually uses.
 */
public final class ArduinoBuildManifest {
    public final boolean valid;
    /** JSON schema version: 1 for base manifests, 2 when source filenames are included. */
    public final int formatVersion;
    public final String fingerprint;
    public final String message;
    public final String sourceFingerprint;
    public final String boardId;
    public final String corePackageId;
    public final String coreVersion;
    public final String coreArchitecture;
    public final Map<String, String> libraryVersions;
    public final List<String> sourceFiles;

    private ArduinoBuildManifest(boolean ok, String hash, String text, String sourceHash,
            String board, String packageId, String version, String architecture,
            Map<String, String> libraries, List<String> files) {
        valid = ok;
        formatVersion = files.isEmpty() ? 1 : 2;
        fingerprint = hash;
        message = text;
        sourceFingerprint = sourceHash;
        boardId = board;
        corePackageId = packageId;
        coreVersion = version;
        coreArchitecture = architecture;
        libraryVersions = Collections.unmodifiableMap(new TreeMap<>(libraries));
        sourceFiles = Collections.unmodifiableList(new ArrayList<>(files));
    }

    public static ArduinoBuildManifest create(String sourceFingerprint, String boardId,
            String corePackageId, String coreVersion, String coreArchitecture,
            Map<String, String> libraryVersions) {
        String source = clean(sourceFingerprint);
        String board = clean(boardId);
        String pkg = clean(corePackageId);
        String version = clean(coreVersion);
        String arch = clean(coreArchitecture);
        Map<String, String> libs = new TreeMap<>();
        Map<String, String> namesIgnoringCase = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (libraryVersions != null) {
            if (libraryVersions.size() > 256) {
                return invalid("Library requirements exceed the limit of 256.", source, board, pkg, version, arch, libs);
            }
            for (Map.Entry<String, String> e : libraryVersions.entrySet()) {
                String name = clean(e.getKey());
                String libVersion = clean(e.getValue());
                if (name.isEmpty() || name.length() > 160 || hasControl(name)
                        || libVersion.isEmpty() || libVersion.length() > 160 || hasControl(libVersion)) {
                    return invalid("Library requirements must have valid names and exact versions.",
                            source, board, pkg, version, arch, libs);
                }
                if (namesIgnoringCase.put(name, libVersion) != null) {
                    return invalid("Duplicate library requirement ignoring case: " + name,
                            source, board, pkg, version, arch, libs);
                }
                libs.put(name, libVersion);
            }
        }
        if (!source.matches("(?i)[0-9a-f]{64}")) {
            return invalid("A valid source snapshot SHA-256 is required.", source, board, pkg, version, arch, libs);
        }
        if (board.isEmpty() || board.length() > 160 || hasControl(board)) {
            return invalid("Select a valid board ID before creating a build manifest.", source, board, pkg, version, arch, libs);
        }
        if (pkg.isEmpty() || version.isEmpty() || arch.isEmpty()) {
            return invalid("Exact core package, version, and architecture are required.", source, board, pkg, version, arch, libs);
        }
        if (!pkg.matches("[A-Za-z0-9._:-]{1,128}")
                || !version.matches("[A-Za-z0-9.+_-]{1,80}")
                || !arch.matches("[A-Za-z0-9._-]{1,80}")) {
            return invalid("Selected core identity contains invalid characters.", source, board, pkg, version, arch, libs);
        }
        StringBuilder canonical = new StringBuilder("AP-IDE-BUILD-MANIFEST-1\n");
        append(canonical, "source", source);
        append(canonical, "board", board);
        append(canonical, "core.package", pkg);
        append(canonical, "core.version", version);
        append(canonical, "core.architecture", arch);
        for (Map.Entry<String, String> e : libs.entrySet()) {
            append(canonical, "library.name", e.getKey());
            append(canonical, "library.version", e.getValue());
        }
        return new ArduinoBuildManifest(true, sha256(canonical.toString()), "Manifest identity created.",
                source, board, pkg, version, arch, libs, Collections.<String>emptyList());
    }


    /** Creates a manifest that also records validated source-tab filenames. */
    public static ArduinoBuildManifest create(String sourceFingerprint, String boardId,
            String corePackageId, String coreVersion, String coreArchitecture,
            Map<String, String> libraryVersions, List<String> sourceFiles) {
        ArduinoBuildManifest base = create(sourceFingerprint, boardId, corePackageId,
                coreVersion, coreArchitecture, libraryVersions);
        if (!base.valid) return base;
        if (sourceFiles == null || sourceFiles.isEmpty() || sourceFiles.size() > 512) {
            return invalid("A source file list containing 1 to 512 names is required.",
                    base.sourceFingerprint, base.boardId, base.corePackageId, base.coreVersion,
                    base.coreArchitecture, base.libraryVersions);
        }
        List<String> names = new ArrayList<>();
        for (String item : sourceFiles) {
            String name = item == null ? "" : item.trim();
            if (name.isEmpty() || name.length() > 255 || name.equals(".") || name.equals("..")
                    || name.contains("/") || name.contains("\\") || hasControl(name)
                    || !hasSupportedSourceExtension(name)) {
                return invalid("Source file list contains an invalid filename or unsupported source extension.",
                        base.sourceFingerprint, base.boardId, base.corePackageId, base.coreVersion,
                        base.coreArchitecture, base.libraryVersions);
            }
            for (String prior : names) {
                if (prior.equalsIgnoreCase(name)) {
                    return invalid("Duplicate source filename ignoring case: " + name,
                            base.sourceFingerprint, base.boardId, base.corePackageId, base.coreVersion,
                            base.coreArchitecture, base.libraryVersions);
                }
            }
            names.add(name);
        }
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        StringBuilder canonical = new StringBuilder("AP-IDE-BUILD-MANIFEST-SOURCES-1\n");
        append(canonical, "base", base.fingerprint);
        for (String name : names) append(canonical, "source.file", name);
        return new ArduinoBuildManifest(true, sha256(canonical.toString()), "Manifest identity created.",
                base.sourceFingerprint, base.boardId, base.corePackageId, base.coreVersion,
                base.coreArchitecture, base.libraryVersions, names);
    }

    /** Stable JSON representation suitable for review or export; this is not a compiler input file. */
    public String toJson() {
        if (!valid) throw new IllegalStateException("Cannot export an invalid build manifest.");
        StringBuilder out = new StringBuilder();
        out.append("{\n");
        jsonNumberField(out, "formatVersion", formatVersion, true);
        jsonField(out, "fingerprint", fingerprint, true);
        jsonField(out, "sourceFingerprint", sourceFingerprint, true);
        jsonField(out, "boardId", boardId, true);
        jsonField(out, "corePackageId", corePackageId, true);
        jsonField(out, "coreVersion", coreVersion, true);
        jsonField(out, "coreArchitecture", coreArchitecture, true);
        if (formatVersion >= 2) {
            out.append("  \"sourceFiles\": [\n");
            for (int i = 0; i < sourceFiles.size(); i++) {
                out.append("    ").append(jsonString(sourceFiles.get(i)));
                if (i + 1 < sourceFiles.size()) out.append(',');
                out.append("\n");
            }
            out.append("  ],\n");
        }
        out.append("  \"libraries\": {");
        if (!libraryVersions.isEmpty()) out.append("\n");
        int index = 0;
        for (Map.Entry<String, String> entry : libraryVersions.entrySet()) {
            out.append("    ").append(jsonString(entry.getKey())).append(": ")
                    .append(jsonString(entry.getValue()));
            if (++index < libraryVersions.size()) out.append(',');
            out.append("\n");
        }
        out.append(libraryVersions.isEmpty() ? "}\n" : "  }\n");
        out.append("}\n");
        return out.toString();
    }

    private static void jsonNumberField(StringBuilder out, String key, int value, boolean comma) {
        out.append("  ").append(jsonString(key)).append(": ").append(value);
        if (comma) out.append(',');
        out.append("\n");
    }

    private static void jsonField(StringBuilder out, String key, String value, boolean comma) {
        out.append("  ").append(jsonString(key)).append(": ").append(jsonString(value));
        if (comma) out.append(',');
        out.append("\n");
    }

    private static String jsonString(String value) {
        StringBuilder out = new StringBuilder(value.length() + 2);
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\b': out.append("\\b"); break;
                case '\f': out.append("\\f"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        out.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        return out.append('"').toString();
    }

    private static ArduinoBuildManifest invalid(String message, String source, String board,
            String pkg, String version, String arch, Map<String, String> libs) {
        return new ArduinoBuildManifest(false, "", message, source, board, pkg, version, arch, libs,
                Collections.<String>emptyList());
    }

    private static boolean hasSupportedSourceExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot <= 0 || dot == filename.length() - 1) return false;
        String extension = filename.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
        return extension.equals("ino") || extension.equals("h") || extension.equals("hpp")
                || extension.equals("c") || extension.equals("cc") || extension.equals("cpp")
                || extension.equals("cxx");
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }

    private static boolean hasControl(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) return true;
        }
        return false;
    }

    private static void append(StringBuilder out, String key, String value) {
        out.append(key.length()).append(':').append(key)
                .append(value.length()).append(':').append(value).append('\n');
    }

    private static String sha256(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(64);
            for (byte b : bytes) out.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
            return out.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable.", impossible);
        }
    }
}

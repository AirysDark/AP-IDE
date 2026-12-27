package org.airysdark.apide;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Deterministic, in-memory source snapshot metadata for future reproducible builds. */
final class SketchBuildSnapshot {
    static final class Source {
        final String name;
        final String content;
        Source(String name, String content) {
            this.name = name == null ? "" : name;
            this.content = content == null ? "" : content;
        }
    }

    static final class Result {
        final boolean valid;
        final String fingerprint;
        final List<String> fileNames;
        final String message;
        Result(boolean valid, String fingerprint, List<String> fileNames, String message) {
            this.valid = valid;
            this.fingerprint = fingerprint;
            this.fileNames = Collections.unmodifiableList(new ArrayList<>(fileNames));
            this.message = message;
        }
    }

    private SketchBuildSnapshot() { }

    static Result create(List<Source> sources) {
        if (sources == null || sources.isEmpty())
            return new Result(false, "", Collections.<String>emptyList(), "No source tabs are open.");
        List<Source> ordered = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (Source source : sources) {
            if (source == null || source.name.trim().isEmpty())
                return new Result(false, "", Collections.<String>emptyList(), "A source tab has no filename.");
            String name = source.name.trim();
            if (name.length() > 255 || name.equals(".") || name.equals("..")
                    || name.contains("/") || name.contains("\\\\"))
                return new Result(false, "", Collections.<String>emptyList(),
                        "Source filename must be a leaf filename of at most 255 characters: " + name);
            for (int i = 0; i < name.length(); i++) {
                if (Character.isISOControl(name.charAt(i)))
                    return new Result(false, "", Collections.<String>emptyList(),
                            "Source filename contains a control character.");
            }
            if (!names.add(name.toLowerCase(Locale.ROOT)))
                return new Result(false, "", Collections.<String>emptyList(),
                        "Duplicate source filename ignoring surrounding whitespace/case: " + name);
            ordered.add(new Source(name, source.content));
        }
        Collections.sort(ordered, Comparator.comparing(s -> s.name.toLowerCase(Locale.ROOT)));
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            List<String> fileNames = new ArrayList<>();
            for (Source source : ordered) {
                fileNames.add(source.name);
                update(digest, source.name);
                update(digest, source.content);
            }
            return new Result(true, hex(digest.digest()), fileNames,
                    "Snapshot fingerprint calculated from current in-memory tab names and contents.");
        } catch (Exception e) {
            return new Result(false, "", fileNames(ordered), "Could not calculate source fingerprint: "
                    + e.getClass().getSimpleName());
        }
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update((byte) (bytes.length >>> 24));
        digest.update((byte) (bytes.length >>> 16));
        digest.update((byte) (bytes.length >>> 8));
        digest.update((byte) bytes.length);
        digest.update(bytes);
    }

    private static List<String> fileNames(List<Source> sources) {
        List<String> result = new ArrayList<>();
        for (Source source : sources) if (source != null) result.add(source.name);
        return result;
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) out.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return out.toString();
    }
}
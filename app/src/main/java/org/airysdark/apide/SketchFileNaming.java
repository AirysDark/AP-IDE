package org.airysdark.apide;

import java.util.Locale;

/** Normalizes Arduino sketch and companion source filenames. */
public final class SketchFileNaming {
    private SketchFileNaming() { }

    /** Only .ino, .h and .cpp are accepted as final source extensions. */
    public static String normalize(String input, String defaultName) {
        String name = input == null ? "" : input.trim();
        if (name.isEmpty()) name = defaultName == null || defaultName.trim().isEmpty()
                ? "sketch.ino" : defaultName.trim();
        name = name.replace('\\', '_').replace('/', '_').replace(':', '_');
        // Correct the common accidental double extension rather than preserving .txt.
        while (name.toLowerCase(Locale.ROOT).endsWith(".ino.txt")) {
            name = name.substring(0, name.length() - 4);
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".ino") || lower.endsWith(".h") || lower.endsWith(".cpp")) {
            return name;
        }
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        if (name.isEmpty()) name = "sketch";
        return name + ".ino";
    }
}

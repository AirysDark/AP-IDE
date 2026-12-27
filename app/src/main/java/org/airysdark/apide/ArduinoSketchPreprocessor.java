package org.airysdark.apide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Deterministic first-stage Arduino .ino source normalizer.
 *
 * <p>Tabs must be supplied in Arduino processing order: the primary sketch tab first,
 * followed by any additional .ino tabs. This stage joins source and ensures Arduino.h
 * is included. It intentionally does not attempt C++ function-prototype generation;
 * a token-aware preprocessor is required before this output can be treated as a complete
 * replacement for arduino-builder/Arduino CLI preprocessing.</p>
 */
public final class ArduinoSketchPreprocessor {
    private ArduinoSketchPreprocessor() {}

    public static final class SourceTab {
        public final String filename;
        public final String source;

        public SourceTab(String filename, String source) {
            this.filename = filename;
            this.source = source;
        }
    }

    public static final class Result {
        public final String generatedSource;
        public final List<String> sourceFiles;

        private Result(String generatedSource, List<String> sourceFiles) {
            this.generatedSource = generatedSource;
            this.sourceFiles = Collections.unmodifiableList(new ArrayList<>(sourceFiles));
        }
    }

    public static Result preprocess(List<SourceTab> tabs) {
        if (tabs == null || tabs.isEmpty()) {
            throw new IllegalArgumentException("At least one .ino tab is required.");
        }
        List<String> filenames = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        StringBuilder combined = new StringBuilder();
        for (int i = 0; i < tabs.size(); i++) {
            SourceTab tab = tabs.get(i);
            if (tab == null) throw new IllegalArgumentException("Source tab must not be null.");
            String filename = normalizeFilename(tab.filename);
            String key = filename.toLowerCase(Locale.ROOT);
            if (!seen.add(key)) {
                throw new IllegalArgumentException("Duplicate .ino filename: " + filename);
            }
            if (tab.source == null) {
                throw new IllegalArgumentException("Source must not be null: " + filename);
            }
            filenames.add(filename);
            String source = normalizeNewlines(tab.source);
            if (source.startsWith("\uFEFF")) source = source.substring(1);
            if (i > 0 && combined.length() > 0 && combined.charAt(combined.length() - 1) != '\n') {
                combined.append('\n');
            }
            combined.append("// AP-IDE source tab: ").append(filename).append('\n');
            combined.append(source);
            if (combined.length() == 0 || combined.charAt(combined.length() - 1) != '\n') {
                combined.append('\n');
            }
        }

        String joined = combined.toString();
        if (!hasArduinoHeaderInclude(joined)) {
            joined = "#include <Arduino.h>\n" + joined;
        }
        return new Result(joined, filenames);
    }

    private static String normalizeFilename(String value) {
        if (value == null) throw new IllegalArgumentException("Source filename is required.");
        String name = value.trim();
        if (name.isEmpty() || name.length() > 255 || name.contains("/") || name.contains("\\")
                || name.equals(".") || name.equals("..")
                || name.indexOf('\n') >= 0 || name.indexOf('\r') >= 0
                || name.indexOf('\0') >= 0 || !name.toLowerCase(Locale.ROOT).endsWith(".ino")) {
            throw new IllegalArgumentException("Invalid .ino filename: " + value);
        }
        return name;
    }

    private static String normalizeNewlines(String source) {
        return source.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static boolean hasArduinoHeaderInclude(String source) {
        // Deliberately conservative: only recognize a conventional direct include line.
        for (String line : source.split("\n", -1)) {
            String trimmed = line.trim();
            if (trimmed.matches("#\\s*include\\s*[<\"]Arduino\\.h[>\"]\\s*")) return true;
        }
        return false;
    }
}

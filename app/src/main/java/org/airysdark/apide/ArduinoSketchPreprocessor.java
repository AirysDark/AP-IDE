package org.airysdark.apide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Locale;
import java.util.Set;

/**
 * Deterministic first-stage Arduino .ino source normalizer.
 *
 * <p>Tabs must be supplied in Arduino processing order: the primary sketch tab first,
 * followed by any additional .ino tabs. This stage joins source and ensures Arduino.h
 * is included and conservative prototypes are inserted for simple top-level function
 * definitions. This is not a complete C++ lexer or a replacement for Arduino CLI preprocessing.</p>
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
        joined = insertFunctionPrototypes(joined);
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

    /**
     * Inserts prototypes for simple top-level function definitions. The masked view keeps
     * offsets/newlines stable while hiding comments and ordinary string/character literals.
     * Complex declarations that do not match this conservative grammar are left untouched.
     */
    private static String insertFunctionPrototypes(String source) {
        String masked = maskCommentsAndLiterals(source);
        Pattern definition = Pattern.compile(
                "(?m)^([ \\t]*(?:(?:[A-Za-z_][A-Za-z0-9_]*|::|[*&<>])+[ \\t:*&<>]*\\s+)+)"
                + "([A-Za-z_][A-Za-z0-9_]*)[ \\t]*\\(([^;{}]*)\\)[ \\t]*\\{");
        Matcher matcher = definition.matcher(masked);
        List<String> prototypes = new ArrayList<>();
        while (matcher.find()) {
            String name = matcher.group(2);
            if ("setup".equals(name) || "loop".equals(name)) continue;
            String signature = source.substring(matcher.start(1), matcher.end(3) + 1).trim();
            if (signature.indexOf('#') >= 0 || signature.contains("operator")) continue;
            String prototype = signature + ";";
            if (!prototypes.contains(prototype)) prototypes.add(prototype);
        }
        if (prototypes.isEmpty()) return source;
        StringBuilder block = new StringBuilder();
        block.append("// AP-IDE generated function prototypes\\n");
        for (String prototype : prototypes) block.append(prototype).append('\\n');
        int insertion = 0;
        Matcher include = Pattern.compile("(?m)^\\s*#\\s*include\\s*[<\\"].*?[>\\"]\\s*$").matcher(masked);
        while (include.find()) {
            if (source.substring(include.start(), include.end()).contains("Arduino.h")) {
                insertion = include.end();
                break;
            }
        }
        if (insertion == 0) {
            int newline = source.indexOf('\\n');
            insertion = newline < 0 ? source.length() : newline + 1;
        } else if (insertion < source.length() && source.charAt(insertion) == '\\n') {
            insertion++;
        }
        return source.substring(0, insertion) + block + source.substring(insertion);
    }

    private static String maskCommentsAndLiterals(String source) {
        StringBuilder out = new StringBuilder(source.length());
        boolean block = false, line = false, string = false, character = false, escape = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i), next = i + 1 < source.length() ? source.charAt(i + 1) : 0;
            if (c == '\\n') {
                out.append('\\n'); line = false; string = false; character = false; escape = false; continue;
            }
            if (line) { out.append(' '); continue; }
            if (block) {
                out.append(' ');
                if (c == '*' && next == '/') { out.append(' '); i++; block = false; }
                continue;
            }
            if (string || character) {
                out.append(' ');
                if (escape) escape = false;
                else if (c == '\\\\') escape = true;
                else if (string && c == '"') string = false;
                else if (character && c == '\\'') character = false;
                continue;
            }
            if (c == '/' && next == '/') { out.append("  "); i++; line = true; }
            else if (c == '/' && next == '*') { out.append("  "); i++; block = true; }
            else if (c == '"') { out.append(' '); string = true; }
            else if (c == '\\'') { out.append(' '); character = true; }
            else out.append(c);
        }
        return out.toString();
    }

    private static boolean hasArduinoHeaderInclude(String source) {
        // Ignore comments when identifying a real include directive. This is a
        // focused scanner, not a complete C++ lexer (raw-string edge cases remain).
        StringBuilder visible = new StringBuilder(source.length());
        boolean blockComment = false;
        boolean stringLiteral = false;
        boolean charLiteral = false;
        boolean escaped = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            char next = i + 1 < source.length() ? source.charAt(i + 1) : 0;
            if (c == 10) {
                visible.append('\n');
                stringLiteral = false;
                charLiteral = false;
                escaped = false;
                continue;
            }
            if (blockComment) {
                if (c == '*' && next == '/') {
                    blockComment = false;
                    i++;
                }
                continue;
            }
            if (stringLiteral || charLiteral) {
                visible.append(' ');
                if (escaped) {
                    escaped = false;
                } else if (c == 92) {
                    escaped = true;
                } else if (stringLiteral && c == 34) {
                    stringLiteral = false;
                } else if (charLiteral && c == 39) {
                    charLiteral = false;
                }
                continue;
            }
            if (c == '/' && next == '*') {
                blockComment = true;
                i++;
            } else if (c == '/' && next == '/') {
                while (i < source.length() && source.charAt(i) != 10) i++;
                if (i < source.length()) i--;
            } else if (c == 34) {
                stringLiteral = true;
                visible.append(' ');
            } else if (c == 39) {
                charLiteral = true;
                visible.append(' ');
            } else {
                visible.append(c);
            }
        }
        for (String line : visible.toString().split("\n", -1)) {
            String trimmed = line.trim();
            if (trimmed.matches("#\\s*include\\s*<Arduino\\.h>\\s*")
                    || trimmed.matches("#\\s*include\\s*\"Arduino\\.h\"\\s*")) {
                return true;
            }
        }
        return false;
    }
}

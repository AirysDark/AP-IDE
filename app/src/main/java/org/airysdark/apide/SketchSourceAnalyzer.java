package org.airysdark.apide;

/** Conservative offline checks, not a C++ parser or compiler. */
final class SketchSourceAnalyzer {
    private SketchSourceAnalyzer() { }
    static final class Result {
        final boolean passed;
        final String message;
        Result(boolean passed, String message) { this.passed = passed; this.message = message; }
    }

    static Result analyze(String source) {
        if (source == null || source.trim().isEmpty())
            return new Result(false, "Check failed: sketch is empty.");
        String code = stripCommentsAndLiterals(source);
        if (!java.util.regex.Pattern.compile("\\bvoid\\s+setup\\s*\\(").matcher(code).find())
            return new Result(false, "Check failed: missing void setup().");
        if (!java.util.regex.Pattern.compile("\\bvoid\\s+loop\\s*\\(").matcher(code).find())
            return new Result(false, "Check failed: missing void loop().");

        int braces = 0;
        boolean string = false, character = false, line = false, block = false, escaped = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            char n = i + 1 < source.length() ? source.charAt(i + 1) : '\0';
            if (line) { if (c == '\n') line = false; continue; }
            if (block) { if (c == '*' && n == '/') { block = false; i++; } continue; }
            if (string || character) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (string && c == '"') string = false;
                else if (character && c == '\'') character = false;
                continue;
            }
            if (c == '/' && n == '/') { line = true; i++; }
            else if (c == '/' && n == '*') { block = true; i++; }
            else if (c == '"') string = true;
            else if (c == '\'') character = true;
            else if (c == '{') braces++;
            else if (c == '}' && --braces < 0)
                return new Result(false, "Check failed: extra closing brace near character " + i + ".");
        }
        if (string) return new Result(false, "Check warning: a string literal may not be closed.");
        if (character) return new Result(false, "Check warning: a character literal may not be closed.");
        if (block) return new Result(false, "Check warning: a block comment may not be closed.");
        if (braces != 0) return new Result(false, "Check failed: braces are unbalanced.");
        return new Result(true, "Basic checks passed. This is not a compile; board and library errors are not detected.");
    }

    private static String stripCommentsAndLiterals(String source) {
        StringBuilder out = new StringBuilder(source.length());
        boolean string = false, character = false, line = false, block = false, escaped = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            char n = i + 1 < source.length() ? source.charAt(i + 1) : '\0';
            if (line) { out.append(c == '\n' ? '\n' : ' '); if (c == '\n') line = false; continue; }
            if (block) {
                if (c == '*' && n == '/') { out.append("  "); i++; block = false; }
                else out.append(c == '\n' ? '\n' : ' ');
                continue;
            }
            if (string || character) {
                out.append(c == '\n' ? '\n' : ' ');
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (string && c == '"') string = false;
                else if (character && c == '\'') character = false;
                continue;
            }
            if (c == '/' && n == '/') { out.append("  "); i++; line = true; }
            else if (c == '/' && n == '*') { out.append("  "); i++; block = true; }
            else if (c == '"') { out.append(' '); string = true; escaped = false; }
            else if (c == '\'') { out.append(' '); character = true; escaped = false; }
            else out.append(c);
        }
        return out.toString();
    }
}

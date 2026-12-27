package org.airysdark.apide;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Conservative multi-tab sketch checks. This is not a C++ parser or compiler. */
final class SketchProjectAnalyzer {
    static final class SourceFile {
        final String name;
        final String source;
        SourceFile(String name, String source) {
            this.name = name == null ? "" : name;
            this.source = source == null ? "" : source;
        }
    }

    static final class Result {
        final boolean passed;
        final String message;
        Result(boolean passed, String message) { this.passed = passed; this.message = message; }
    }

    private SketchProjectAnalyzer() { }

    static Result analyze(List<SourceFile> files) {
        if (files == null || files.isEmpty())
            return new Result(false, "Check failed: sketch has no open source files.");
        Set<String> names = new HashSet<>();
        StringBuilder ino = new StringBuilder();
        int inoCount = 0, companionCount = 0;
        for (SourceFile file : files) {
            if (file == null || file.name.trim().isEmpty())
                return new Result(false, "Check failed: a source tab has no filename.");
            String normalized = file.name.trim().toLowerCase(Locale.ROOT);
            if (!names.add(normalized))
                return new Result(false, "Check failed: duplicate tab filename '" + file.name + "'.");
            int dot = normalized.lastIndexOf('.');
            String extension = dot < 0 ? "" : normalized.substring(dot);
            if (".ino".equals(extension)) {
                inoCount++;
                ino.append("\n// AP-IDE tab: ").append(file.name).append("\n")
                        .append(file.source).append("\n");
            } else if (".h".equals(extension) || ".hpp".equals(extension)
                    || ".c".equals(extension) || ".cc".equals(extension)
                    || ".cpp".equals(extension) || ".cxx".equals(extension)) {
                companionCount++;
            } else {
                return new Result(false, "Check failed: unsupported source tab extension for '"
                        + file.name + "'. Supported: .ino, .h, .hpp, .c, .cc, .cpp, .cxx.");
            }
        }
        if (inoCount == 0)
            return new Result(false, "Check failed: the project has no .ino sketch tab.");
        SketchSourceAnalyzer.Result base = SketchSourceAnalyzer.analyze(ino.toString());
        if (!base.passed) return new Result(false, base.message);
        return new Result(true, "Basic multi-file checks passed: " + inoCount + " .ino tab(s), "
                + companionCount + " companion source file(s). This is not a compile; "
                + "C/C++ syntax, includes, board definitions, and library errors are not detected.");
    }
}
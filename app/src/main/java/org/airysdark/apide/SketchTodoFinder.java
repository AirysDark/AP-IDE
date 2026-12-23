package org.airysdark.apide;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds TODO/FIXME markers in source without modifying the sketch. */
final class SketchTodoFinder {
    private static final Pattern MARKER =
            Pattern.compile("(?i)\\b(TODO|FIXME)\\b[^\\r\\n]*");

    private SketchTodoFinder() { }

    static final class Result {
        final int totalMatches;
        final int displayedMatches;
        final String message;

        Result(int totalMatches, int displayedMatches, String message) {
            this.totalMatches = totalMatches;
            this.displayedMatches = displayedMatches;
            this.message = message;
        }
    }

    static Result find(String source, int limit) {
        if (source == null || source.isEmpty()) {
            return new Result(0, 0, "No TODO or FIXME notes found.");
        }
        if (limit < 1) throw new IllegalArgumentException("limit must be positive");

        Matcher matcher = MARKER.matcher(source);
        StringBuilder output = new StringBuilder();
        int line = 1;
        int cursor = 0;
        int total = 0;
        int displayed = 0;

        while (matcher.find()) {
            while (cursor < matcher.start()) {
                if (source.charAt(cursor++) == '\n') line++;
            }
            total++;
            if (displayed < limit) {
                if (displayed > 0) output.append('\n');
                output.append("Line ").append(line).append(": ").append(matcher.group());
                displayed++;
            }
        }

        if (total == 0) return new Result(0, 0, "No TODO or FIXME notes found.");
        if (total > displayed) {
            output.append("\n\nShowing ").append(displayed).append(" of ")
                    .append(total).append(" matches.");
        }
        return new Result(total, displayed, output.toString());
    }
}

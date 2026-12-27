package org.airysdark.apide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded parser and resolver for Arduino platform.txt properties; never executes recipes. */
public final class ArduinoPlatformRecipe {
    public static final int MAX_PROPERTIES = 12000;
    public static final int MAX_LINE_LENGTH = 16384;
    public static final int MAX_RESOLUTION_DEPTH = 64;
    private static final Pattern VARIABLE = Pattern.compile("\\$\\{([^}]+)}");

    public static final class Result {
        public final boolean valid;
        public final Map<String, String> properties;
        public final String message;
        private Result(boolean valid, Map<String, String> properties, String message) {
            this.valid = valid;
            this.properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
            this.message = message;
        }
    }

    private ArduinoPlatformRecipe() { }

    public static Result parse(String text) {
        Map<String, String> values = new LinkedHashMap<>();
        if (text == null) return fail(values, "Platform properties are missing.");
        String[] lines = text.split("\\r?\\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.length() > MAX_LINE_LENGTH) return fail(values, "Property line exceeds the size limit at line " + (i + 1) + ".");
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) continue;
            int equals = line.indexOf('=');
            if (equals <= 0) return fail(values, "Malformed property at line " + (i + 1) + "; expected key=value.");
            String key = line.substring(0, equals).trim();
            String value = line.substring(equals + 1).trim();
            if (!key.matches("[A-Za-z0-9_.-]{1,200}")) return fail(values, "Invalid property key at line " + (i + 1) + ".");
            if (values.containsKey(key)) return fail(values, "Duplicate property key: " + key);
            values.put(key, value);
            if (values.size() > MAX_PROPERTIES) return fail(values, "Platform properties exceed the safety limit.");
        }
        return new Result(true, values, "Parsed " + values.size() + " platform properties.");
    }

    public static String resolve(String value, Map<String, String> properties) throws ResolutionException {
        if (value == null || properties == null) throw new ResolutionException("Value and property map are required.");
        return resolve(value, properties, new HashSet<String>(), 0);
    }

    private static String resolve(String value, Map<String, String> properties, Set<String> stack, int depth)
            throws ResolutionException {
        if (depth > MAX_RESOLUTION_DEPTH) throw new ResolutionException("Property expansion exceeded the depth limit.");
        Matcher matcher = VARIABLE.matcher(value);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            String key = matcher.group(1);
            if (!properties.containsKey(key)) throw new ResolutionException("Unresolved platform property: " + key);
            if (!stack.add(key)) throw new ResolutionException("Circular platform property reference: " + key);
            String replacement;
            try { replacement = resolve(properties.get(key), properties, stack, depth + 1); }
            finally { stack.remove(key); }
            matcher.appendReplacement(output, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(output);
        if (output.indexOf("$" + "{") >= 0) throw new ResolutionException("Malformed property placeholder.");
        return output.toString();
    }

    /** Tokenizes argv without invoking a shell or interpreting shell operators. */
    public static List<String> tokenize(String command) throws ResolutionException {
        if (command == null || command.trim().isEmpty()) throw new ResolutionException("Recipe command is empty.");
        List<String> args = new ArrayList<>();
        StringBuilder token = new StringBuilder();
        char quote = 0;
        boolean escaped = false;
        boolean tokenStarted = false;
        for (int i = 0; i < command.length(); i++) {
            char c = command.charAt(i);
            if (escaped) { token.append(c); escaped = false; tokenStarted = true; continue; }
            if (c == 92) { escaped = true; tokenStarted = true; continue; }
            if (quote != 0) {
                if (c == quote) quote = 0;
                else token.append(c);
                tokenStarted = true;
                continue;
            }
            if (c == 34 || c == 39) { quote = c; tokenStarted = true; continue; }
            if (Character.isWhitespace(c)) {
                if (tokenStarted) { args.add(token.toString()); token.setLength(0); tokenStarted = false; }
                continue;
            }
            token.append(c);
            tokenStarted = true;
        }
        if (escaped) throw new ResolutionException("Recipe command ends with an incomplete escape.");
        if (quote != 0) throw new ResolutionException("Recipe command contains an unmatched quote.");
        if (tokenStarted) args.add(token.toString());
        if (args.isEmpty()) throw new ResolutionException("Recipe command contains no arguments.");
        return Collections.unmodifiableList(args);
    }

    private static Result fail(Map<String, String> values, String message) {
        return new Result(false, values, message);
    }

    public static final class ResolutionException extends Exception {
        public ResolutionException(String message) { super(message); }
    }
}

package org.airysdark.apide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds a deterministic, non-executing command plan from Arduino platform recipes.
 * This class does not launch tools and does not establish that a toolchain runs on Android.
 */
public final class ArduinoBuildPlan {
    public static final class Plan {
        public final boolean valid;
        public final String recipeKey;
        public final List<String> arguments;
        public final Map<String, String> properties;
        public final String message;

        private Plan(boolean valid, String recipeKey, List<String> arguments,
                Map<String, String> properties, String message) {
            this.valid = valid;
            this.recipeKey = recipeKey;
            this.arguments = Collections.unmodifiableList(new ArrayList<>(arguments));
            this.properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
            this.message = message;
        }
    }

    private ArduinoBuildPlan() { }

    /**
     * Merges platform defaults with selected-board properties (board values take precedence),
     * expands the named recipe and tokenizes it into argv without shell evaluation.
     */
    public static Plan create(ArduinoPlatformRecipe.Result platform, Map<String, String> boardProperties,
            String recipeKey) {
        Map<String, String> merged = new LinkedHashMap<>();
        if (platform == null || !platform.valid) {
            return invalid(recipeKey, merged, "A valid parsed platform.txt is required.");
        }
        merged.putAll(platform.properties);
        if (boardProperties != null) {
            for (Map.Entry<String, String> entry : boardProperties.entrySet()) {
                String key = entry.getKey();
                String value = entry.getValue();
                if (key == null || !key.matches("[A-Za-z0-9_.-]{1,200}") || value == null) {
                    return invalid(recipeKey, merged, "Board properties contain an invalid key or null value.");
                }
                merged.put(key, value);
            }
        }
        if (recipeKey == null || !recipeKey.matches("[A-Za-z0-9_.-]{1,200}")) {
            return invalid(recipeKey, merged, "A valid recipe property key is required.");
        }
        String recipe = merged.get(recipeKey);
        if (recipe == null || recipe.trim().isEmpty()) {
            return invalid(recipeKey, merged, "Required recipe is missing or empty: " + recipeKey);
        }
        try {
            String expanded = ArduinoPlatformRecipe.resolve(recipe, merged);
            List<String> args = ArduinoPlatformRecipe.tokenize(expanded);
            if (args.get(0).trim().isEmpty()) {
                return invalid(recipeKey, merged, "Recipe resolves to an empty executable.");
            }
            return new Plan(true, recipeKey, args, merged,
                    "Resolved " + recipeKey + " into " + args.size() + " command arguments; not executed.");
        } catch (ArduinoPlatformRecipe.ResolutionException ex) {
            return invalid(recipeKey, merged, "Could not resolve recipe " + recipeKey + ": " + ex.getMessage());
        }
    }

    private static Plan invalid(String recipeKey, Map<String, String> properties, String message) {
        return new Plan(false, recipeKey, Collections.<String>emptyList(), properties, message);
    }
}

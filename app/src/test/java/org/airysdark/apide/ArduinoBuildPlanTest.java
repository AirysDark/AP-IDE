package org.airysdark.apide;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.Assert.*;

public class ArduinoBuildPlanTest {
    @Test public void expandsRecipeAndBoardOverridesPlatformDefaults() {
        ArduinoPlatformRecipe.Result platform = ArduinoPlatformRecipe.parse(
                "compiler.path=/tools/gcc\nboard.flags=-DDEFAULT\nrecipe.cpp.o.pattern=\"\u0024{compiler.path}\" -c \"\u0024{source}\" \u0024{board.flags}");
        Map<String, String> board = new LinkedHashMap<>();
        board.put("source", "/work/My Sketch.cpp");
        board.put("board.flags", "-DSELECTED_BOARD");
        ArduinoBuildPlan.Plan plan = ArduinoBuildPlan.create(platform, board, "recipe.cpp.o.pattern");
        assertTrue(plan.message, plan.valid);
        assertEquals(Arrays.asList("/tools/gcc", "-c", "/work/My Sketch.cpp", "-DSELECTED_BOARD"), plan.arguments);
        assertEquals("-DSELECTED_BOARD", plan.properties.get("board.flags"));
        assertTrue(plan.message.contains("not executed"));
    }

    @Test public void reportsMissingRecipe() {
        ArduinoBuildPlan.Plan plan = ArduinoBuildPlan.create(
                ArduinoPlatformRecipe.parse("compiler.path=/tools/gcc"),
                Collections.<String, String>emptyMap(), "recipe.cpp.o.pattern");
        assertFalse(plan.valid);
        assertTrue(plan.message.contains("missing or empty"));
        assertTrue(plan.arguments.isEmpty());
    }

    @Test public void reportsUnresolvedVariablesAndMalformedCommands() {
        ArduinoBuildPlan.Plan unresolved = ArduinoBuildPlan.create(
                ArduinoPlatformRecipe.parse("recipe.compile=compiler \u0024{missing}"),
                null, "recipe.compile");
        assertFalse(unresolved.valid);
        assertTrue(unresolved.message.contains("Unresolved"));

        ArduinoBuildPlan.Plan malformed = ArduinoBuildPlan.create(
                ArduinoPlatformRecipe.parse("recipe.compile=compiler \"unterminated"),
                null, "recipe.compile");
        assertFalse(malformed.valid);
        assertTrue(malformed.message.contains("quote"));
    }

    @Test public void rejectsInvalidBoardPropertyAndRecipeKey() {
        Map<String, String> invalid = new LinkedHashMap<>();
        invalid.put("bad key", "value");
        assertFalse(ArduinoBuildPlan.create(ArduinoPlatformRecipe.parse("recipe=x"), invalid, "recipe").valid);
        assertFalse(ArduinoBuildPlan.create(ArduinoPlatformRecipe.parse("recipe=x"), null, "../recipe").valid);
    }

    @Test public void shellOperatorsRemainPlainArguments() {
        ArduinoBuildPlan.Plan plan = ArduinoBuildPlan.create(
                ArduinoPlatformRecipe.parse("recipe.compile=compiler -c source && echo ignored"),
                null, "recipe.compile");
        assertTrue(plan.valid);
        assertEquals(Arrays.asList("compiler", "-c", "source", "&&", "echo", "ignored"), plan.arguments);
    }
}

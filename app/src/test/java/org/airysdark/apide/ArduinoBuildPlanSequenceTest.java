package org.airysdark.apide;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class ArduinoBuildPlanSequenceTest {
    @Test public void resolvesOrderedCompileAndLinkRecipes() {
        ArduinoPlatformRecipe.Result platform = ArduinoPlatformRecipe.parse(
                "compiler.path=/tools/gcc\nrecipe.compile=\u0024{compiler.path} -c source.cpp\nrecipe.link=\u0024{compiler.path} source.o -o firmware.elf");
        ArduinoBuildPlanSequence sequence = ArduinoBuildPlanSequence.create(platform,
                Collections.<String, String>emptyMap(),
                Arrays.asList("recipe.compile", "recipe.link"));

        assertTrue(sequence.message, sequence.valid);
        assertEquals(-1, sequence.failedStepIndex);
        assertEquals(2, sequence.steps.size());
        assertEquals("/tools/gcc", sequence.steps.get(0).arguments.get(0));
        assertEquals("firmware.elf", sequence.steps.get(1).arguments.get(4));
        assertTrue(sequence.message.contains("none were executed"));
    }

    @Test public void stopsAtFirstInvalidRecipe() {
        ArduinoPlatformRecipe.Result platform = ArduinoPlatformRecipe.parse(
                "recipe.compile=compiler -c source.cpp");
        ArduinoBuildPlanSequence sequence = ArduinoBuildPlanSequence.create(platform, null,
                Arrays.asList("recipe.compile", "recipe.link", "recipe.upload"));

        assertFalse(sequence.valid);
        assertEquals(1, sequence.failedStepIndex);
        assertEquals(2, sequence.steps.size());
        assertFalse(sequence.steps.get(1).valid);
        assertTrue(sequence.message.contains("step 2"));
    }

    @Test public void rejectsEmptySequence() {
        ArduinoBuildPlanSequence sequence = ArduinoBuildPlanSequence.create(
                ArduinoPlatformRecipe.parse("recipe.compile=compiler"), null,
                Collections.<String>emptyList());
        assertFalse(sequence.valid);
        assertEquals(0, sequence.steps.size());
        assertEquals(0, sequence.failedStepIndex);
    }
}

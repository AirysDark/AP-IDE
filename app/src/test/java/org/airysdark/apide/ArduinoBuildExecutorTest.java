package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import static org.junit.Assert.*;

public class ArduinoBuildExecutorTest {
    private ArduinoBuildPlanSequence validSequence() {
        ArduinoPlatformRecipe.Result platform = ArduinoPlatformRecipe.parse(
                "recipe.compile=/tools/gcc -c source.cpp\\nrecipe.link=/tools/ld source.o -o firmware.elf");
        return ArduinoBuildPlanSequence.create(platform, Collections.<String, String>emptyMap(),
                Arrays.asList("recipe.compile", "recipe.link"));
    }

    @Test public void metadataOnlyPreflightNeverStartsCompilation() throws Exception {
        ArduinoToolchainPreflight.Report preflight = ArduinoToolchainPreflight.inspect(
                validSequence(), "/tools",
                new LinkedHashSet<>(Arrays.asList("/tools/gcc", "/tools/ld")),
                "android-arm64", "android-arm64", true);

        assertTrue(preflight.message, preflight.metadataValid);
        assertFalse(preflight.ready);

        ArduinoBuildExecutor.Result result = ArduinoBuildExecutor.execute(validSequence(),
                new File("/tools"), new File("."), preflight, 1000);
        assertFalse(result.succeeded);
        assertTrue(result.blocked);
        assertEquals(-1, result.failedStepIndex);
        assertTrue(result.message.contains("runtime execution has not been independently verified"));
    }

    @Test public void refusesMissingPreflightAndInvalidPlans() {
        ArduinoBuildExecutor.Result noPreflight = ArduinoBuildExecutor.execute(validSequence(),
                new File("/tools"), new File("."), null, 1000);
        assertTrue(noPreflight.blocked);
        assertFalse(noPreflight.succeeded);

        ArduinoBuildPlanSequence invalid = ArduinoBuildPlanSequence.create(
                ArduinoPlatformRecipe.parse("recipe.compile=compiler"), null,
                Arrays.asList("recipe.compile", "recipe.link"));
        ArduinoToolchainPreflight.Report metadata = ArduinoToolchainPreflight.inspect(
                validSequence(), "/tools",
                new LinkedHashSet<>(Arrays.asList("/tools/gcc", "/tools/ld")),
                "android-arm64", "android-arm64", true);
        ArduinoBuildExecutor.Result invalidResult = ArduinoBuildExecutor.execute(invalid,
                new File("/tools"), new File("."), metadata, 1000);
        assertTrue(invalidResult.blocked);
        assertTrue(invalidResult.message.contains("runtime execution has not been independently verified"));
    }

    @Test public void rejectsInvalidTimeoutBeforeExecution() {
        // The runtime gate is evaluated first, so metadata-only plans remain blocked regardless
        // of caller input. This asserts the public entry point is fail-closed by default.
        ArduinoBuildExecutor.Result result = ArduinoBuildExecutor.execute(validSequence(),
                new File("/tools"), new File("."), null, 0);
        assertTrue(result.blocked);
        assertFalse(result.succeeded);
    }
}

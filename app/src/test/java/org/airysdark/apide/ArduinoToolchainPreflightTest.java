package org.airysdark.apide;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import static org.junit.Assert.*;

public class ArduinoToolchainPreflightTest {
    private ArduinoBuildPlanSequence validSequence() {
        ArduinoPlatformRecipe.Result platform = ArduinoPlatformRecipe.parse(
                "recipe.compile=/tools/gcc -c source.cpp\nrecipe.link=/tools/ld source.o -o firmware.elf");
        return ArduinoBuildPlanSequence.create(platform, Collections.<String, String>emptyMap(),
                Arrays.asList("recipe.compile", "recipe.link"));
    }

    @Test public void metadataCanPassWithoutEnablingCompilation() {
        Set<String> tools = new LinkedHashSet<>(Arrays.asList("/tools/gcc", "/tools/ld"));
        ArduinoToolchainPreflight.Report report = ArduinoToolchainPreflight.inspect(
                validSequence(), "/tools", tools, "android-arm64", "android-arm64", true);

        assertTrue(report.message, report.metadataValid);
        assertFalse("Metadata alone must not enable compilation", report.ready);
        assertTrue(report.message.contains("runtime execution compatibility is not proven"));
    }

    @Test public void blocksHostMismatchAndUnverifiedInstall() {
        Set<String> tools = new LinkedHashSet<>(Arrays.asList("/tools/gcc", "/tools/ld"));
        ArduinoToolchainPreflight.Report host = ArduinoToolchainPreflight.inspect(
                validSequence(), "/tools", tools, "linux-x86_64", "android-arm64", true);
        assertFalse(host.metadataValid);
        assertTrue(host.message.contains("host mismatch"));

        ArduinoToolchainPreflight.Report install = ArduinoToolchainPreflight.inspect(
                validSequence(), "/tools", tools, "android-arm64", "android-arm64", false);
        assertFalse(install.metadataValid);
        assertTrue(install.message.contains("not been verified"));
    }

    @Test public void blocksUnlistedExecutableAndPathTraversal() {
        Set<String> incompleteTools = new LinkedHashSet<>(Collections.singletonList("/tools/gcc"));
        ArduinoToolchainPreflight.Report missing = ArduinoToolchainPreflight.inspect(
                validSequence(), "/tools", incompleteTools, "android-arm64", "android-arm64", true);
        assertFalse(missing.metadataValid);
        assertTrue(missing.message.contains("not in the verified tool inventory"));

        Set<String> unsafe = new LinkedHashSet<>(Arrays.asList("/tools/gcc", "/tools/../outside/ld"));
        ArduinoToolchainPreflight.Report traversal = ArduinoToolchainPreflight.inspect(
                validSequence(), "/tools", unsafe, "android-arm64", "android-arm64", true);
        assertFalse(traversal.metadataValid);
        assertTrue(traversal.message.contains("invalid or outside"));
    }

    @Test public void rejectsNonNormalizedRootsAndDirectoryLikeExecutables() {
        Set<String> tools = new LinkedHashSet<>(Arrays.asList("/tools/gcc", "/tools/ld"));

        ArduinoToolchainPreflight.Report trailingRoot = ArduinoToolchainPreflight.inspect(
                validSequence(), "/tools/", tools, "android-arm64", "android-arm64", true);
        assertFalse("Tool root with trailing slash is not normalized", trailingRoot.metadataValid);

        Set<String> directoryLike = new LinkedHashSet<>(Arrays.asList("/tools/gcc/", "/tools/ld"));
        ArduinoToolchainPreflight.Report trailingExecutable = ArduinoToolchainPreflight.inspect(
                validSequence(), "/tools", directoryLike, "android-arm64", "android-arm64", true);
        assertFalse("Executable path must identify a file, not a directory", trailingExecutable.metadataValid);

        Set<String> prefixSibling = new LinkedHashSet<>(Arrays.asList("/toolshed/gcc", "/tools/ld"));
        ArduinoToolchainPreflight.Report sibling = ArduinoToolchainPreflight.inspect(
                validSequence(), "/tools", prefixSibling, "android-arm64", "android-arm64", true);
        assertFalse("Sibling prefix must not count as inside root", sibling.metadataValid);
    }

    @Test public void blocksInvalidPlan() {
        ArduinoBuildPlanSequence invalid = ArduinoBuildPlanSequence.create(
                ArduinoPlatformRecipe.parse("recipe.compile=compiler"), null,
                Arrays.asList("recipe.compile", "recipe.link"));
        ArduinoToolchainPreflight.Report report = ArduinoToolchainPreflight.inspect(
                invalid, "/tools", new LinkedHashSet<>(Collections.singletonList("/tools/compiler")),
                "android-arm64", "android-arm64", true);
        assertFalse(report.metadataValid);
        assertTrue(report.message.contains("complete valid multi-stage build plan"));
    }
}

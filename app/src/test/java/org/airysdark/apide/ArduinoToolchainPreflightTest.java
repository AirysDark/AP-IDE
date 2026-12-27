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

    @Test public void filesystemPreflightRequiresRealExecutableFiles() throws Exception {
        java.nio.file.Path root = java.nio.file.Files.createTempDirectory("apide-preflight-root");
        java.nio.file.Path compiler = root.resolve("gcc");
        java.nio.file.Path linker = root.resolve("ld");
        java.nio.file.Files.write(compiler, new byte[] { 1, 2, 3 });
        java.nio.file.Files.write(linker, new byte[] { 4, 5, 6 });
        assertTrue(compiler.toFile().setExecutable(true));
        assertTrue(linker.toFile().setExecutable(true));
        Set<String> tools = new LinkedHashSet<>(Arrays.asList(compiler.toString(), linker.toString()));

        ArduinoPlatformRecipe.Result platform = ArduinoPlatformRecipe.parse(
                "recipe.compile=" + compiler + " -c source.cpp\\nrecipe.link=" + linker + " source.o -o firmware.elf");
        ArduinoBuildPlanSequence sequence = ArduinoBuildPlanSequence.create(platform,
                Collections.<String, String>emptyMap(), Arrays.asList("recipe.compile", "recipe.link"));
        ArduinoToolchainPreflight.Report valid = ArduinoToolchainPreflight.inspectFiles(
                sequence, root.toFile(), tools, "android-arm64", "android-arm64", true);
        assertTrue(valid.message, valid.metadataValid);
        assertFalse("Filesystem checks must not independently enable compilation", valid.ready);
        assertTrue(valid.message.contains("runtime execution compatibility is not proven"));

        Set<String> missing = new LinkedHashSet<>(Arrays.asList(compiler.toString(),
                root.resolve("missing-linker").toString()));
        ArduinoToolchainPreflight.Report invalid = ArduinoToolchainPreflight.inspectFiles(
                sequence, root.toFile(), missing, "android-arm64", "android-arm64", true);
        assertFalse(invalid.metadataValid);
        assertTrue(invalid.message.contains("Filesystem verification failed"));
    }

}

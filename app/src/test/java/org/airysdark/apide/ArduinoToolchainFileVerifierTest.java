package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import static org.junit.Assert.*;

public class ArduinoToolchainFileVerifierTest {
    @Test public void acceptsExistingExecutableWithinRoot() throws IOException {
        Path root = Files.createTempDirectory("apide-tool-root");
        Path executable = root.resolve("compiler");
        Files.write(executable, new byte[] { 1, 2, 3 });
        assertTrue("test filesystem must allow executable-bit setup", executable.toFile().setExecutable(true));

        Set<String> paths = new LinkedHashSet<>(Arrays.asList(executable.toAbsolutePath().normalize().toString()));
        ArduinoToolchainFileVerifier.Report report =
                ArduinoToolchainFileVerifier.verify(root.toFile(), paths);
        assertTrue(report.message, report.valid);
        assertEquals(1, report.verifiedExecutables.size());
    }

    @Test public void rejectsMissingNonExecutableAndOutsideFiles() throws IOException {
        Path root = Files.createTempDirectory("apide-tool-root");
        Path missing = root.resolve("missing");
        ArduinoToolchainFileVerifier.Report absent =
                ArduinoToolchainFileVerifier.verify(root.toFile(),
                        new LinkedHashSet<>(Arrays.asList(missing.toString())));
        assertFalse(absent.valid);
        assertTrue(absent.message.contains("missing"));

        Path outside = Files.createTempFile("apide-outside", ".bin");
        outside.toFile().setExecutable(true);
        ArduinoToolchainFileVerifier.Report escaped =
                ArduinoToolchainFileVerifier.verify(root.toFile(),
                        new LinkedHashSet<>(Arrays.asList(outside.toString())));
        assertFalse(escaped.valid);
        assertTrue(escaped.message.contains("outside"));
    }

    @Test public void rejectsSymlinkExecutable() throws IOException {
        Path root = Files.createTempDirectory("apide-tool-root");
        Path target = root.resolve("real-tool");
        Files.write(target, new byte[] { 1 });
        target.toFile().setExecutable(true);
        Path link = root.resolve("linked-tool");
        Files.createSymbolicLink(link, target.getFileName());

        ArduinoToolchainFileVerifier.Report report =
                ArduinoToolchainFileVerifier.verify(root.toFile(),
                        new LinkedHashSet<>(Arrays.asList(link.toString())));
        assertFalse(report.valid);
        assertTrue(report.message.contains("symbolic link"));
    }
}

package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.Assert.*;

public class ArduinoToolchainLayoutValidatorTest {
    @Test public void acceptsContainedExecutableButDoesNotClaimAbiCompatibility() throws Exception {
        Path root = Files.createTempDirectory("apide-toolchain");
        Path bin = Files.createDirectories(root.resolve("bin"));
        Path compiler = Files.createFile(bin.resolve("avr-gcc"));
        assertTrue(compiler.toFile().setExecutable(true));
        ArduinoToolchainLayoutValidator.Report report =
                ArduinoToolchainLayoutValidator.validate(root.toFile(), "bin/avr-gcc");
        assertTrue(report.message, report.valid);
        assertEquals(compiler.toFile().getCanonicalFile(), report.executable);
        assertTrue(report.message.contains("binary compatibility is not verified"));
    }

    @Test public void rejectsAbsoluteAndTraversalPaths() throws Exception {
        Path root = Files.createTempDirectory("apide-toolchain-paths");
        assertFalse(ArduinoToolchainLayoutValidator.validate(root.toFile(), "/bin/avr-gcc").valid);
        assertFalse(ArduinoToolchainLayoutValidator.validate(root.toFile(), "../outside").valid);
        assertFalse(ArduinoToolchainLayoutValidator.validate(root.toFile(), "bin//avr-gcc").valid);
    }

    @Test public void rejectsMissingAndNonExecutableFiles() throws Exception {
        Path root = Files.createTempDirectory("apide-toolchain-missing");
        assertFalse(ArduinoToolchainLayoutValidator.validate(root.toFile(), "bin/avr-gcc").valid);
        Path compiler = Files.createFile(root.resolve("compiler"));
        compiler.toFile().setExecutable(false);
        ArduinoToolchainLayoutValidator.Report report =
                ArduinoToolchainLayoutValidator.validate(root.toFile(), "compiler");
        if (!compiler.toFile().canExecute()) {
            assertFalse(report.valid);
            assertTrue(report.message.contains("not marked executable"));
        }
    }

    @Test public void rejectsSymbolicLinkExecutableWhenSupported() throws Exception {
        Path root = Files.createTempDirectory("apide-toolchain-symlink");
        Path actual = Files.createFile(root.resolve("real-compiler"));
        actual.toFile().setExecutable(true);
        Path link = root.resolve("compiler-link");
        try {
            Files.createSymbolicLink(link, actual.getFileName());
        } catch (UnsupportedOperationException | java.io.IOException | SecurityException e) {
            return;
        }
        assertFalse(ArduinoToolchainLayoutValidator.validate(root.toFile(), "compiler-link").valid);
    }
}

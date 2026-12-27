package org.airysdark.apide;

import org.junit.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.Assert.*;

public class ArduinoAndroidCompilerPreflightTest {
    private byte[] arm64ElfHeader() {
        byte[] b = new byte[24];
        b[0] = 0x7f; b[1] = 'E'; b[2] = 'L'; b[3] = 'F';
        b[4] = 2; b[5] = 1; b[6] = 1;
        b[16] = 2; b[18] = (byte) 183;
        b[20] = 1;
        return b;
    }

    @Test public void combinesContainedPathAndArm64ElfChecks() throws Exception {
        Path root = Files.createTempDirectory("apide-preflight");
        Path binary = root.resolve("bin/compiler");
        Files.createDirectories(binary.getParent());
        Files.write(binary, arm64ElfHeader());
        assertTrue("Test host must support executable files", binary.toFile().setExecutable(true));
        ArduinoAndroidCompilerPreflight.Report report =
                ArduinoAndroidCompilerPreflight.validate(root.toFile(), "bin/compiler");
        assertTrue(report.message, report.valid);
        assertEquals(binary.toFile().getCanonicalFile(), report.executable);
        assertTrue(report.message.contains("not verified"));
    }

    @Test public void blocksWrongArchitectureAfterPathPasses() throws Exception {
        Path root = Files.createTempDirectory("apide-preflight-wrong-arch");
        Path binary = root.resolve("compiler");
        byte[] b = arm64ElfHeader();
        b[18] = 62;
        Files.write(binary, b);
        assertTrue(binary.toFile().setExecutable(true));
        ArduinoAndroidCompilerPreflight.Report report =
                ArduinoAndroidCompilerPreflight.validate(root.toFile(), "compiler");
        assertFalse(report.valid);
        assertTrue(report.message.contains("ELF check failed"));
    }

    @Test public void blocksTraversalBeforeInspectingBinary() throws Exception {
        Path root = Files.createTempDirectory("apide-preflight-traversal");
        ArduinoAndroidCompilerPreflight.Report report =
                ArduinoAndroidCompilerPreflight.validate(root.toFile(), "../compiler");
        assertFalse(report.valid);
        assertTrue(report.message.contains("Path check failed"));
    }
}

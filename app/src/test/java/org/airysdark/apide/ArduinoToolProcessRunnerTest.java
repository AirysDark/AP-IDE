package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class ArduinoToolProcessRunnerTest {
    private File printf() {
        File candidate = new File("/usr/bin/printf");
        if (candidate.isFile() && candidate.canExecute()) return candidate;
        return new File("/bin/printf");
    }

    @Test public void passesArgumentsWithoutShellSplittingAndCapturesOutput() throws Exception {
        File tool = printf();
        if (!tool.isFile() || !tool.canExecute()) return;
        Path cwd = Files.createTempDirectory("apide-tool-run");
        ArduinoToolProcessRunner.Result result = ArduinoToolProcessRunner.run(
                tool, Arrays.asList("%s|%s", "hello world", "$(not-a-shell)"), cwd.toFile(), 2000);
        assertTrue(result.message, result.started);
        assertTrue(result.message, result.succeeded());
        assertEquals("hello world|$(not-a-shell)", result.output);
    }

    @Test public void rejectsInvalidInputsAndNonExecutableCandidate() throws Exception {
        Path cwd = Files.createTempDirectory("apide-tool-invalid");
        assertFalse(ArduinoToolProcessRunner.run(null, Collections.<String>emptyList(),
                cwd.toFile(), 1000).started);
        assertFalse(ArduinoToolProcessRunner.run(printf(),
                Arrays.asList("bad" + ((char) 0) + "arg"), cwd.toFile(), 1000).started);
        File notExecutable = Files.createTempFile("apide-tool-not-executable", ".tmp").toFile();
        notExecutable.setExecutable(false);
        if (!notExecutable.canExecute()) {
            assertFalse(ArduinoToolProcessRunner.run(notExecutable, Collections.<String>emptyList(),
                    cwd.toFile(), 1000).started);
        }
    }

    @Test public void terminatesTimedOutTool() throws Exception {
        File tool = new File("/bin/sleep");
        if (!tool.isFile() || !tool.canExecute()) tool = new File("/usr/bin/sleep");
        if (!tool.isFile() || !tool.canExecute()) return;
        Path cwd = Files.createTempDirectory("apide-tool-timeout");
        long startedAt = System.nanoTime();
        ArduinoToolProcessRunner.Result result = ArduinoToolProcessRunner.run(
                tool, Collections.singletonList("2"), cwd.toFile(), 50);
        long elapsedMillis = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(
                System.nanoTime() - startedAt);
        assertTrue(result.message, result.started);
        assertTrue("Expected timeout result: " + result.message, result.timedOut);
        assertFalse(result.succeeded());
        assertTrue("Timed-out process should not hold the caller for the full sleep duration",
                elapsedMillis < 1500);
    }

    @Test public void capsCapturedOutput() throws Exception {
        File tool = printf();
        if (!tool.isFile() || !tool.canExecute()) return;
        Path cwd = Files.createTempDirectory("apide-tool-output");
        ArduinoToolProcessRunner.Result result = ArduinoToolProcessRunner.run(
                tool, Arrays.asList("%s", "0123456789"), cwd.toFile(), 2000, 4);
        assertTrue(result.succeeded());
        assertEquals("0123\n[output truncated at 4 bytes]", result.output);
        assertTrue(result.outputTruncated);
    }

    @Test public void reportsNonZeroExitAsFailure() throws Exception {
        File tool = new File("/bin/false");
        if (!tool.isFile() || !tool.canExecute()) tool = new File("/usr/bin/false");
        if (!tool.isFile() || !tool.canExecute()) return;
        Path cwd = Files.createTempDirectory("apide-tool-exit");
        ArduinoToolProcessRunner.Result result = ArduinoToolProcessRunner.run(
                tool, Collections.<String>emptyList(), cwd.toFile(), 2000);
        assertTrue(result.message, result.started);
        assertFalse(result.succeeded());
        assertTrue("Non-zero exit code expected: " + result.exitCode, result.exitCode != 0);
    }

    @Test public void rejectsSymbolicLinkExecutable() throws Exception {
        File tool = printf();
        if (!tool.isFile() || !tool.canExecute()) return;
        Path cwd = Files.createTempDirectory("apide-tool-symlink");
        Path link = cwd.resolve("tool-link");
        try {
            Files.createSymbolicLink(link, tool.toPath());
        } catch (UnsupportedOperationException | java.io.IOException | SecurityException e) {
            return;
        }
        ArduinoToolProcessRunner.Result result = ArduinoToolProcessRunner.run(
                link.toFile(), Collections.<String>emptyList(), cwd.toFile(), 1000);
        assertFalse("Symbolic-link executable must be rejected", result.started);
    }

    @Test public void rejectsNonPositiveTimeoutAndOutputLimit() throws Exception {
        File tool = printf();
        Path cwd = Files.createTempDirectory("apide-tool-limits");
        assertFalse(ArduinoToolProcessRunner.run(tool, Collections.<String>emptyList(),
                cwd.toFile(), 0).started);
        assertFalse(ArduinoToolProcessRunner.run(tool, Collections.<String>emptyList(),
                cwd.toFile(), 1000, 0).started);
    }
}

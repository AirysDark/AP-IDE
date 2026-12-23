package org.airysdark.apide;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Narrow root-command boundary for the first milestone.
 * Only a fixed identity probe is allowed; callers cannot supply commands or arguments.
 */
public final class RootCommandRunner {
    private static final long TIMEOUT_SECONDS = 12;
    private static final int MAX_OUTPUT_BYTES = 8192;
    private static final String IDENTITY_COMMAND = "id";

    private RootCommandRunner() { }

    public static final class Result {
        public final boolean success;
        public final String output;
        public final String message;

        private Result(boolean success, String output, String message) {
            this.success = success;
            this.output = output;
            this.message = message;
        }
    }

    /** A cancellable identity check session. It exposes no arbitrary command interface. */
    public static final class Session {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final AtomicReference<Process> activeProcess = new AtomicReference<>();

        public void cancel() {
            cancelled.set(true);
            Process process = activeProcess.get();
            if (process != null) {
                process.destroy();
                try {
                    if (!process.waitFor(300, TimeUnit.MILLISECONDS)) process.destroyForcibly();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    process.destroyForcibly();
                }
            }
        }

        public Result runIdentityCheck() {
            Process process = null;
            try {
                if (cancelled.get()) return new Result(false, "", "Root check cancelled.");
                process = new ProcessBuilder("su", "-c", IDENTITY_COMMAND)
                        .redirectErrorStream(true)
                        .start();
                activeProcess.set(process);
                if (cancelled.get()) process.destroyForcibly();

                boolean finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                if (cancelled.get()) {
                    process.destroyForcibly();
                    return new Result(false, "", "Root check cancelled.");
                }
                if (!finished) {
                    process.destroy();
                    if (!process.waitFor(500, TimeUnit.MILLISECONDS)) process.destroyForcibly();
                    return new Result(false, "", "Timed out after " + TIMEOUT_SECONDS
                            + " seconds. Authorization may have been denied or left unanswered.");
                }

                String output = readBounded(process.getInputStream(), MAX_OUTPUT_BYTES).trim();
                int exitCode = process.exitValue();
                if (exitCode != 0) {
                    return new Result(false, output, "su exited with code " + exitCode
                            + (output.isEmpty() ? "." : ": " + output));
                }
                if (!output.contains("uid=0")) {
                    return new Result(false, output,
                            "The identity command did not confirm uid=0; root is not confirmed.");
                }
                return new Result(true, output, "");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (process != null) process.destroyForcibly();
                return new Result(false, "", cancelled.get()
                        ? "Root check cancelled." : "Root check was interrupted.");
            } catch (Exception e) {
                if (process != null) process.destroyForcibly();
                String detail = e.getMessage();
                return new Result(false, "", detail == null || detail.trim().isEmpty()
                        ? e.getClass().getSimpleName() : detail);
            } finally {
                activeProcess.set(null);
            }
        }
    }

    private static String readBounded(InputStream input, int limit) throws Exception {
        try (InputStream in = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int count;
            int remaining = limit;
            while (remaining > 0 && (count = in.read(buffer, 0, Math.min(buffer.length, remaining))) != -1) {
                output.write(buffer, 0, count);
                remaining -= count;
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}

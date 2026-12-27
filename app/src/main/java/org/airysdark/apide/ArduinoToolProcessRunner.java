package org.airysdark.apide;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Small process boundary for future compiler tools. Arguments are passed directly to ProcessBuilder
 * (never through a shell); this class does not make an untrusted compiler safe.
 */
public final class ArduinoToolProcessRunner {
    public static final int DEFAULT_MAX_OUTPUT_BYTES = 256 * 1024;

    public static final class Result {
        public final boolean started;
        public final boolean timedOut;
        public final int exitCode;
        public final String output;
        public final boolean outputTruncated;
        public final String message;

        private Result(boolean started, boolean timedOut, int exitCode, String output,
                boolean outputTruncated, String message) {
            this.started = started;
            this.timedOut = timedOut;
            this.exitCode = exitCode;
            this.output = output;
            this.outputTruncated = outputTruncated;
            this.message = message;
        }

        public boolean succeeded() {
            return started && !timedOut && exitCode == 0;
        }
    }

    private ArduinoToolProcessRunner() { }

    public static Result run(File executable, List<String> arguments, File workingDirectory,
            long timeoutMillis) {
        return run(executable, arguments, workingDirectory, timeoutMillis, DEFAULT_MAX_OUTPUT_BYTES);
    }

    public static Result run(File executable, List<String> arguments, File workingDirectory,
            long timeoutMillis, int maxOutputBytes) {
        if (executable == null || arguments == null || workingDirectory == null) {
            return failure("Executable, arguments, and working directory are required.");
        }
        if (timeoutMillis <= 0 || maxOutputBytes <= 0) {
            return failure("Timeout and output limit must be positive.");
        }
        try {
            File exe = executable.getCanonicalFile();
            File cwd = workingDirectory.getCanonicalFile();
            if (!exe.isFile() || !exe.canExecute() || java.nio.file.Files.isSymbolicLink(executable.toPath())) {
                return failure("Tool must be an existing, executable, non-symlink file.");
            }
            if (!cwd.isDirectory() || java.nio.file.Files.isSymbolicLink(workingDirectory.toPath())) {
                return failure("Working directory must be an existing, non-symlink directory.");
            }
            List<String> command = new ArrayList<>();
            command.add(exe.getPath());
            for (String argument : arguments) {
                if (argument == null || argument.indexOf('\0') >= 0) {
                    return failure("Tool arguments cannot be null or contain NUL characters.");
                }
                command.add(argument);
            }
            Process process;
            try {
                process = new ProcessBuilder(command).directory(cwd).redirectErrorStream(true).start();
            } catch (IOException | SecurityException e) {
                return failure("Could not start tool: " + e.getMessage());
            }
            BoundedCollector collector = new BoundedCollector(process.getInputStream(), maxOutputBytes);
            Thread reader = new Thread(collector, "ap-ide-tool-output");
            reader.setDaemon(true);
            reader.start();

            boolean completed;
            try {
                completed = process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                process.destroy();
                if (process.isAlive()) process.destroyForcibly();
                Thread.currentThread().interrupt();
                joinQuietly(reader);
                return new Result(true, false, -1, collector.text(), collector.truncated(),
                        "Tool execution was interrupted.");
            }
            if (!completed) {
                process.destroy();
                try {
                    if (!process.waitFor(200, TimeUnit.MILLISECONDS)) process.destroyForcibly();
                } catch (InterruptedException e) {
                    process.destroyForcibly();
                    Thread.currentThread().interrupt();
                }
            }
            joinQuietly(reader);
            int exit = completed ? process.exitValue() : -1;
            String output = collector.text();
            boolean truncated = collector.truncated();
            if (truncated) output += "\n[output truncated at " + maxOutputBytes + " bytes]";
            if (!completed) return new Result(true, true, -1, output, truncated,
                    "Tool timed out and was terminated.");
            return new Result(true, false, exit, output, truncated,
                    exit == 0 ? "Tool completed." : "Tool exited with code " + exit + ".");
        } catch (IOException | SecurityException e) {
            return failure("Could not safely inspect tool paths: " + e.getMessage());
        }
    }

    private static void joinQuietly(Thread thread) {
        try {
            thread.join(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Result failure(String message) {
        return new Result(false, false, -1, "", false, message);
    }

    private static final class BoundedCollector implements Runnable {
        private final InputStream input;
        private final int limit;
        private final ByteArrayOutputStream captured = new ByteArrayOutputStream();
        private volatile boolean truncated;

        BoundedCollector(InputStream input, int limit) {
            this.input = input;
            this.limit = limit;
        }

        @Override public void run() {
            byte[] buffer = new byte[4096];
            try (InputStream in = input) {
                int count;
                while ((count = in.read(buffer)) != -1) {
                    synchronized (captured) {
                        int remaining = limit - captured.size();
                        if (remaining > 0) captured.write(buffer, 0, Math.min(remaining, count));
                        if (count > remaining) truncated = true;
                    }
                }
            } catch (IOException ignored) {
                // Process termination can close the stream while the collector is draining it.
            }
        }

        String text() {
            synchronized (captured) {
                return new String(captured.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
            }
        }

        boolean truncated() { return truncated; }
    }
}

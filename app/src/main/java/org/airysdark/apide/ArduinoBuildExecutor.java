package org.airysdark.apide;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Executes an ordered Arduino build plan only after the toolchain preflight explicitly
 * marks runtime execution as ready. Metadata-only preflight currently never enables execution.
 */
public final class ArduinoBuildExecutor {
    public static final int MAX_STEPS = 128;
    public static final int MAX_TOTAL_OUTPUT_CHARS = 512 * 1024;

    public static final class Result {
        public final boolean succeeded;
        public final boolean blocked;
        public final int failedStepIndex;
        public final String output;
        public final String message;

        private Result(boolean succeeded, boolean blocked, int failedStepIndex,
                String output, String message) {
            this.succeeded = succeeded;
            this.blocked = blocked;
            this.failedStepIndex = failedStepIndex;
            this.output = output;
            this.message = message;
        }
    }

    private ArduinoBuildExecutor() { }

    /** Runs each recipe stage in order, stopping on the first failure. */
    public static Result execute(ArduinoBuildPlanSequence sequence, File toolchainRoot,
            File workingDirectory, ArduinoToolchainPreflight.Report preflight,
            long timeoutMillis) {
        if (sequence == null || !sequence.valid || sequence.steps.isEmpty()) {
            return blocked("A complete, valid ordered build plan is required.");
        }
        if (sequence.steps.size() > MAX_STEPS) {
            return blocked("Build plan exceeds the maximum of " + MAX_STEPS + " steps.");
        }
        if (timeoutMillis <= 0) {
            return blocked("A positive per-step timeout is required.");
        }
        if (preflight == null || !preflight.ready) {
            return blocked("Arduino compilation is disabled: Android toolchain runtime execution "
                    + "has not been independently verified.");
        }
        if (toolchainRoot == null || workingDirectory == null) {
            return blocked("Toolchain root and build working directory are required.");
        }

        final File root;
        final File cwd;
        try {
            if (Files.isSymbolicLink(toolchainRoot.toPath())
                    || Files.isSymbolicLink(workingDirectory.toPath())) {
                return blocked("Toolchain root and working directory cannot be symbolic links.");
            }
            root = toolchainRoot.getCanonicalFile();
            cwd = workingDirectory.getCanonicalFile();
            if (!root.isDirectory() || !cwd.isDirectory()) {
                return blocked("Toolchain root and working directory must already exist as directories.");
            }
        } catch (IOException | SecurityException ex) {
            return blocked("Could not safely resolve build directories.");
        }

        String rootPrefix = root.getPath().endsWith(File.separator)
                ? root.getPath() : root.getPath() + File.separator;
        StringBuilder output = new StringBuilder();
        for (int i = 0; i < sequence.steps.size(); i++) {
            ArduinoBuildPlan.Plan step = sequence.steps.get(i);
            if (step == null || !step.valid || step.arguments.isEmpty()) {
                return failed(i, output, "Build step " + (i + 1) + " is invalid.");
            }

            final File executable;
            try {
                File candidate = new File(step.arguments.get(0));
                if (!candidate.isAbsolute() || Files.isSymbolicLink(candidate.toPath())) {
                    return failed(i, output, "Build step " + (i + 1)
                            + " executable must be an absolute, non-symlink file.");
                }
                executable = candidate.getCanonicalFile();
                if (!executable.getPath().startsWith(rootPrefix)
                        || !executable.isFile() || !executable.canExecute()) {
                    return failed(i, output, "Build step " + (i + 1)
                            + " executable is missing, non-executable, or outside the toolchain root.");
                }
            } catch (IOException | SecurityException ex) {
                return failed(i, output, "Could not safely validate executable for step " + (i + 1) + ".");
            }

            List<String> arguments = new ArrayList<>(step.arguments.subList(1, step.arguments.size()));
            ArduinoToolProcessRunner.Result process = ArduinoToolProcessRunner.run(
                    executable, arguments, cwd, timeoutMillis);
            appendOutput(output, "=== " + step.recipeKey + " ===\n" + process.output);
            if (!process.succeeded()) {
                return failed(i, output, "Build stopped at step " + (i + 1) + " ("
                        + step.recipeKey + "): " + process.message);
            }
        }
        return new Result(true, false, -1, output.toString(),
                "All " + sequence.steps.size() + " build steps completed.");
    }

    static void appendOutput(StringBuilder output, String next) {
        if (output == null || next == null || output.length() >= MAX_TOTAL_OUTPUT_CHARS) return;
        final String marker = "\\n[combined build output reached its limit]";
        int remaining = MAX_TOTAL_OUTPUT_CHARS - output.length();
        if (next.length() + 1 <= remaining) {
            output.append(next).append('\\n');
            return;
        }
        if (remaining <= marker.length()) {
            output.append(next, 0, Math.min(remaining, next.length()));
            return;
        }
        int contentBudget = remaining - marker.length();
        output.append(next, 0, Math.min(contentBudget, next.length()));
        output.append(marker);
    }

    private static Result blocked(String message) {
        return new Result(false, true, -1, "", message);
    }

    private static Result failed(int stepIndex, StringBuilder output, String message) {
        return new Result(false, false, stepIndex, output.toString(), message);
    }
}

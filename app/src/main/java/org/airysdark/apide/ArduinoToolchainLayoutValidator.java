package org.airysdark.apide;

import java.io.File;
import java.io.IOException;

/**
 * Read-only validation for a future Android-native compiler executable.
 * This class never changes permissions or executes the candidate binary.
 */
public final class ArduinoToolchainLayoutValidator {
    public static final class Report {
        public final boolean valid;
        public final File executable;
        public final String message;

        private Report(boolean valid, File executable, String message) {
            this.valid = valid;
            this.executable = executable;
            this.message = message;
        }
    }

    private ArduinoToolchainLayoutValidator() { }

    public static Report validate(File toolchainRoot, String relativeExecutable) {
        if (toolchainRoot == null || relativeExecutable == null || relativeExecutable.trim().isEmpty()) {
            return fail("Toolchain root and relative executable path are required.");
        }
        String path = relativeExecutable.trim().replace('\\', '/');
        if (path.startsWith("/") || path.matches("^[A-Za-z]:.*")) {
            return fail("Executable path must be relative to the toolchain root.");
        }
        String[] parts = path.split("/", -1);
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                return fail("Executable path contains an empty or traversal segment.");
            }
        }
        try {
            if (!toolchainRoot.isDirectory() || isSymlink(toolchainRoot)) {
                return fail("Toolchain root must be an existing non-symlink directory.");
            }
            File canonicalRoot = toolchainRoot.getCanonicalFile();
            File current = canonicalRoot;
            for (String part : parts) {
                current = new File(current, part);
                if (isSymlink(current)) {
                    return fail("Toolchain executable path contains a symbolic link.");
                }
            }
            File canonicalExecutable = current.getCanonicalFile();
            String rootPath = canonicalRoot.getPath() + File.separator;
            if (!canonicalExecutable.getPath().startsWith(rootPath)) {
                return fail("Executable resolves outside the toolchain root.");
            }
            if (!canonicalExecutable.isFile()) {
                return fail("Compiler executable is missing or is not a regular file.");
            }
            if (!canonicalExecutable.canExecute()) {
                return fail("Compiler file is not marked executable on this device.");
            }
            return new Report(true, canonicalExecutable,
                    "Executable path is contained and executable; binary compatibility is not verified.");
        } catch (IOException | SecurityException e) {
            return fail("Could not safely inspect toolchain path: " + e.getMessage());
        }
    }

    private static boolean isSymlink(File file) throws IOException {
        return java.nio.file.Files.isSymbolicLink(file.toPath());
    }

    private static Report fail(String message) {
        return new Report(false, null, message);
    }
}

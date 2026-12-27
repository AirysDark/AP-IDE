package org.airysdark.apide;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Filesystem verification for a staged toolchain inventory.
 * This verifies file placement and executable permissions only; it never launches tools.
 */
public final class ArduinoToolchainFileVerifier {
    public static final class Report {
        public final boolean valid;
        public final String message;
        public final Set<String> verifiedExecutables;

        private Report(boolean valid, String message, Set<String> verifiedExecutables) {
            this.valid = valid;
            this.message = message;
            this.verifiedExecutables = Collections.unmodifiableSet(
                    new LinkedHashSet<>(verifiedExecutables));
        }
    }

    private ArduinoToolchainFileVerifier() { }

    public static Report verify(File toolRoot, Set<String> executablePaths) {
        if (toolRoot == null || executablePaths == null || executablePaths.isEmpty()) {
            return invalid("A toolchain root and non-empty executable inventory are required.");
        }
        try {
            Path suppliedRoot = toolRoot.toPath().toAbsolutePath().normalize();
            if (Files.isSymbolicLink(suppliedRoot)) {
                return invalid("Toolchain root must not be a symbolic link.");
            }
            Path root = toolRoot.getCanonicalFile().toPath();
            if (!suppliedRoot.equals(root)) {
                return invalid("Toolchain root must already be canonical and normalized.");
            }
            if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(root)) {
                return invalid("Toolchain root must be an existing non-symlink directory.");
            }
            Set<String> verified = new LinkedHashSet<>();
            for (String raw : executablePaths) {
                if (raw == null || raw.trim().isEmpty()) {
                    return invalid("Executable inventory contains an empty path.");
                }
                Path candidate = new File(raw).toPath();
                if (!candidate.isAbsolute() || !candidate.normalize().toString().equals(raw)
                        || raw.endsWith(File.separator)) {
                    return invalid("Executable path is not absolute and normalized.");
                }
                Path normalized = candidate.normalize();
                if (!normalized.startsWith(root) || normalized.equals(root)) {
                    return invalid("Executable path is outside the toolchain root.");
                }
                Path cursor = root;
                Path relative = root.relativize(normalized);
                for (Path part : relative) {
                    cursor = cursor.resolve(part);
                    if (Files.isSymbolicLink(cursor)) {
                        return invalid("Executable path contains a symbolic link.");
                    }
                }
                if (!Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS)) {
                    return invalid("Declared executable is missing or is not a regular file.");
                }
                if (!Files.isExecutable(normalized)) {
                    return invalid("Declared executable does not have executable permission.");
                }
                String canonical = normalized.toFile().getCanonicalPath();
                if (!canonical.equals(raw)) {
                    return invalid("Executable path does not match its canonical path.");
                }
                verified.add(canonical);
            }
            return new Report(true, "All declared executable files exist, are contained, and are executable.", verified);
        } catch (IOException | SecurityException ex) {
            return invalid("Could not safely verify toolchain files: " + ex.getClass().getSimpleName());
        }
    }

    private static Report invalid(String message) {
        return new Report(false, message, Collections.<String>emptySet());
    }
}

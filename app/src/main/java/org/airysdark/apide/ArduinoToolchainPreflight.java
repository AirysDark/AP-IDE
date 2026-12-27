package org.airysdark.apide;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Conservative metadata preflight for a planned toolchain.
 * This class never opens, loads, or executes the named tool files.
 */
public final class ArduinoToolchainPreflight {
    public static final class Report {
        /** True only when all metadata checks pass; this is not execution readiness. */
        public final boolean metadataValid;
        /** Always false until Android-native execution has been independently validated. */
        public final boolean ready;
        public final String message;

        private Report(boolean metadataValid, boolean ready, String message) {
            this.metadataValid = metadataValid;
            this.ready = ready;
            this.message = message;
        }
    }

    private ArduinoToolchainPreflight() { }

    /**
     * Checks plan validity, exact declared executable paths, root containment, and host identity.
     * toolRoot and declaredExecutables must be canonicalized by the caller from trusted install
     * metadata; this method performs lexical checks only, not filesystem canonicalization.
     */
    public static Report inspect(ArduinoBuildPlanSequence sequence, String toolRoot,
            Set<String> declaredExecutables, String expectedHost, String deviceHost,
            boolean installVerified) {
        if (sequence == null || !sequence.valid) {
            return blocked("A complete valid multi-stage build plan is required.");
        }
        if (!installVerified) {
            return blocked("Toolchain installation has not been verified.");
        }
        if (toolRoot == null || !isAbsoluteCleanPath(toolRoot)) {
            return blocked("Toolchain root must be an absolute normalized path.");
        }
        if (expectedHost == null || expectedHost.trim().isEmpty()
                || deviceHost == null || deviceHost.trim().isEmpty()) {
            return blocked("Expected and device host identifiers are required.");
        }
        if (!expectedHost.equals(deviceHost)) {
            return blocked("Toolchain host mismatch: expected " + expectedHost
                    + " but device reports " + deviceHost + ".");
        }
        if (declaredExecutables == null || declaredExecutables.isEmpty()) {
            return blocked("No verified executable paths are declared.");
        }

        Set<String> safeExecutables = new LinkedHashSet<>();
        for (String path : declaredExecutables) {
            if (path == null || !isAbsoluteCleanPath(path) || !isInsideRoot(toolRoot, path)) {
                return blocked("Declared executable path is invalid or outside the toolchain root.");
            }
            safeExecutables.add(path);
        }

        for (int i = 0; i < sequence.steps.size(); i++) {
            ArduinoBuildPlan.Plan plan = sequence.steps.get(i);
            if (plan.arguments.isEmpty()) {
                return blocked("Build step " + (i + 1) + " has no executable argument.");
            }
            String executable = plan.arguments.get(0);
            if (!isAbsoluteCleanPath(executable) || !isInsideRoot(toolRoot, executable)) {
                return blocked("Build step " + (i + 1) + " executable is not an absolute path inside the toolchain root.");
            }
            if (!safeExecutables.contains(executable)) {
                return blocked("Build step " + (i + 1) + " executable is not in the verified tool inventory.");
            }
        }
        return new Report(true, false,
                "Metadata checks passed, but runtime execution compatibility is not proven; compilation remains blocked.");
    }

    /**
     * Runs metadata checks and then verifies the declared inventory against the actual filesystem.
     * A successful result still does not establish binary-format or Android runtime compatibility.
     */
    public static Report inspectFiles(ArduinoBuildPlanSequence sequence, File toolRoot,
            Set<String> declaredExecutables, String expectedHost, String deviceHost,
            boolean installVerified) {
        if (toolRoot == null) {
            return blocked("A toolchain root is required for filesystem verification.");
        }
        String rootPath;
        try {
            rootPath = toolRoot.getCanonicalPath();
        } catch (java.io.IOException | SecurityException ex) {
            return blocked("Could not resolve toolchain root safely.");
        }
        Report metadata = inspect(sequence, rootPath, declaredExecutables, expectedHost,
                deviceHost, installVerified);
        if (!metadata.metadataValid) {
            return metadata;
        }
        ArduinoToolchainFileVerifier.Report files =
                ArduinoToolchainFileVerifier.verify(toolRoot, declaredExecutables);
        if (!files.valid) {
            return blocked("Filesystem verification failed: " + files.message);
        }
        if (!files.verifiedExecutables.equals(declaredExecutables)) {
            return blocked("Filesystem-verified executable inventory does not match declared inventory.");
        }
        return new Report(true, false,
                "Metadata and filesystem checks passed, but Android runtime execution compatibility is not proven; compilation remains blocked.");
    }

    private static boolean isAbsoluteCleanPath(String path) {
        if (path == null || !path.startsWith("/") || path.endsWith("/") || path.indexOf('\0') >= 0
                || path.indexOf('\n') >= 0 || path.indexOf('\r') >= 0
                || path.contains("\\") || path.contains("//")) return false;
        String[] segments = path.split("/");
        for (String segment : segments) {
            if (".".equals(segment) || "..".equals(segment)) return false;
        }
        return path.length() > 1;
    }

    private static boolean isInsideRoot(String root, String path) {
        if (root == null || path == null || root.endsWith("/")) return false;
        String prefix = root.endsWith("/") ? root : root + "/";
        return path.startsWith(prefix) && !path.equals(root);
    }

    private static Report blocked(String message) {
        return new Report(false, false, message);
    }
}

package org.airysdark.apide;

import java.io.File;

/**
 * Combined read-only preflight for a proposed Android ARM64 compiler executable.
 * A successful report is necessary but not sufficient: runtime linkage and actual compiler
 * operation must be tested on-device before build support can be enabled.
 */
public final class ArduinoAndroidCompilerPreflight {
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

    private ArduinoAndroidCompilerPreflight() { }

    public static Report validate(File toolchainRoot, String relativeExecutable) {
        ArduinoToolchainLayoutValidator.Report layout =
                ArduinoToolchainLayoutValidator.validate(toolchainRoot, relativeExecutable);
        if (!layout.valid) return new Report(false, null, "Path check failed: " + layout.message);

        ArduinoElfBinaryValidator.Report elf =
                ArduinoElfBinaryValidator.validateArm64(layout.executable);
        if (!elf.valid) return new Report(false, layout.executable, "ELF check failed: " + elf.message);

        return new Report(true, layout.executable,
                "Path and basic ARM64 ELF checks passed. Android/Bionic linkage, shared-library "
                + "availability, toolchain completeness, and compiler execution are not verified.");
    }
}

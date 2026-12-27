package org.airysdark.apide;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;

/**
 * Read-only ELF header check for a future Android ARM64 toolchain.
 *
 * This only checks basic ELF structure and AArch64 architecture. It does not prove Android/Bionic
 * compatibility, linker availability, executable permission, dependency completeness, or safety.
 */
public final class ArduinoElfBinaryValidator {
    private static final int ELF_HEADER_PREFIX_BYTES = 24;
    private static final int ELFCLASS64 = 2;
    private static final int ELFDATA2LSB = 1;
    private static final int EV_CURRENT = 1;
    private static final int ET_EXEC = 2;
    private static final int ET_DYN = 3;
    private static final int EM_AARCH64 = 183;

    public static final class Report {
        public final boolean valid;
        public final String message;

        private Report(boolean valid, String message) {
            this.valid = valid;
            this.message = message;
        }
    }

    private ArduinoElfBinaryValidator() { }

    public static Report validateArm64(File candidate) {
        if (candidate == null) return fail("Compiler binary is required.");
        try {
            if (Files.isSymbolicLink(candidate.toPath())) {
                return fail("Compiler binary must not be a symbolic link.");
            }
            if (!Files.isRegularFile(candidate.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                return fail("Compiler binary must be an existing regular file.");
            }
        } catch (SecurityException e) {
            return fail("Could not safely inspect compiler binary path: " + e.getMessage());
        }
        try (FileInputStream input = new FileInputStream(candidate)) {
            byte[] header = new byte[ELF_HEADER_PREFIX_BYTES];
            int offset = 0;
            while (offset < header.length) {
                int count = input.read(header, offset, header.length - offset);
                if (count < 0) return fail("File is too short to contain an ELF header.");
                if (count == 0) continue;
                offset += count;
            }
            if ((header[0] & 0xff) != 0x7f || header[1] != 'E'
                    || header[2] != 'L' || header[3] != 'F') {
                return fail("Compiler binary is not an ELF file.");
            }
            if ((header[4] & 0xff) != ELFCLASS64) {
                return fail("Compiler binary is not 64-bit ELF.");
            }
            if ((header[5] & 0xff) != ELFDATA2LSB) {
                return fail("Compiler binary is not little-endian ELF.");
            }
            if ((header[6] & 0xff) != EV_CURRENT) {
                return fail("Compiler binary uses an unsupported ELF identification version.");
            }
            int type = littleEndian16(header, 16);
            if (type != ET_EXEC && type != ET_DYN) {
                return fail("ELF file type is not an executable or shared-object binary.");
            }
            int machine = littleEndian16(header, 18);
            if (machine != EM_AARCH64) {
                return fail("Compiler binary is not for the AArch64/ARM64 architecture.");
            }
            long headerVersion = littleEndian32(header, 20);
            if (headerVersion != EV_CURRENT) {
                return fail("ELF header uses an unsupported version.");
            }
            return new Report(true,
                    "ELF header matches 64-bit little-endian AArch64; Android runtime compatibility is not verified.");
        } catch (IOException | SecurityException e) {
            return fail("Could not read compiler ELF header: " + e.getMessage());
        }
    }

    private static int littleEndian16(byte[] bytes, int offset) {
        return (bytes[offset] & 0xff) | ((bytes[offset + 1] & 0xff) << 8);
    }

    private static long littleEndian32(byte[] bytes, int offset) {
        return (bytes[offset] & 0xffL)
                | ((bytes[offset + 1] & 0xffL) << 8)
                | ((bytes[offset + 2] & 0xffL) << 16)
                | ((bytes[offset + 3] & 0xffL) << 24);
    }

    private static Report fail(String message) {
        return new Report(false, message);
    }
}

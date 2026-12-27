package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.Assert.*;

public class ArduinoElfBinaryValidatorTest {
    private byte[] header(int elfClass, int data, int version, int type, int machine) {
        byte[] bytes = new byte[24];
        bytes[0] = 0x7f;
        bytes[1] = 'E';
        bytes[2] = 'L';
        bytes[3] = 'F';
        bytes[4] = (byte) elfClass;
        bytes[5] = (byte) data;
        bytes[6] = (byte) version;
        bytes[16] = (byte) (type & 0xff);
        bytes[17] = (byte) ((type >> 8) & 0xff);
        bytes[18] = (byte) (machine & 0xff);
        bytes[19] = (byte) ((machine >> 8) & 0xff);
        bytes[20] = 1; // ELF header e_version = EV_CURRENT (little-endian)
        return bytes;
    }

    private ArduinoElfBinaryValidator.Report validate(byte[] bytes) throws Exception {
        Path file = Files.createTempFile("apide-elf", ".bin");
        Files.write(file, bytes);
        return ArduinoElfBinaryValidator.validateArm64(file.toFile());
    }

    @Test public void acceptsArm64LittleEndianExecutableHeader() throws Exception {
        ArduinoElfBinaryValidator.Report report = validate(header(2, 1, 1, 2, 183));
        assertTrue(report.message, report.valid);
        assertTrue(report.message.contains("not verified"));
    }

    @Test public void acceptsArm64SharedObjectHeader() throws Exception {
        assertTrue(validate(header(2, 1, 1, 3, 183)).valid);
    }

    @Test public void rejectsNonElfAndShortFiles() throws Exception {
        assertFalse(validate(new byte[20]).valid);
        assertFalse(validate(new byte[] {0x7f, 'E', 'L', 'F'}).valid);
    }

    @Test public void rejectsWrongClassEndianVersionTypeAndMachine() throws Exception {
        assertFalse(validate(header(1, 1, 1, 2, 183)).valid);
        assertFalse(validate(header(2, 2, 1, 2, 183)).valid);
        assertFalse(validate(header(2, 1, 0, 2, 183)).valid);
        byte[] badHeaderVersion = header(2, 1, 1, 2, 183);
        badHeaderVersion[20] = 2;
        assertFalse(validate(badHeaderVersion).valid);
        assertFalse(validate(new byte[20]).valid);
        assertFalse(validate(header(2, 1, 1, 1, 183)).valid);
        assertFalse(validate(header(2, 1, 1, 2, 62)).valid);
    }

    @Test public void rejectsMissingCandidate() {
        assertFalse(ArduinoElfBinaryValidator.validateArm64(null).valid);
        assertFalse(ArduinoElfBinaryValidator.validateArm64(new File("missing-apide-compiler")).valid);
    }
    @Test public void rejectsDirectoriesAndSymbolicLinks() throws Exception {
        Path directory = Files.createTempDirectory("apide-elf-directory");
        assertFalse(ArduinoElfBinaryValidator.validateArm64(directory.toFile()).valid);

        Path target = Files.createTempFile("apide-elf-target", ".bin");
        Files.write(target, header(2, 1, 1, 2, 183));
        Path link = target.resolveSibling(target.getFileName().toString() + ".link");
        try {
            Files.createSymbolicLink(link, target);
            ArduinoElfBinaryValidator.Report report =
                    ArduinoElfBinaryValidator.validateArm64(link.toFile());
            assertFalse("Symbolic-link candidates must be rejected", report.valid);
            assertTrue(report.message.contains("symbolic link"));
        } catch (UnsupportedOperationException | SecurityException e) {
            // Some CI hosts do not permit creating symbolic links.
        } catch (java.io.IOException e) {
            // A host may have symlink support disabled; the regular-file checks still run.
        }
    }

}


package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

public class ArduinoArtifactBatchValidatorTest {
    @Test public void rejectsNullBatch() throws Exception {
        File root = Files.createTempDirectory("apide-validator-null").toFile();
        CustomPackageInstallJournal journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
        try {
            ArduinoArtifactBatchValidator.validate(null, journal);
            fail("Expected invalid input");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void rejectsUnsupportedArchiveFormatAndMarksRollbackRequired() throws Exception {
        File root = Files.createTempDirectory("apide-validator-format").toFile();
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        File archive = new File(staging, "tool.tar.gz");
        byte[] bytes = new byte[] {0x1f, (byte) 0x8b, 8, 0};
        try (FileOutputStream out = new FileOutputStream(archive)) { out.write(bytes); }
        CustomPackageInstallJournal journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
        journal.begin("example", "1.0", staging, new File(root, "installed"));
        journal.advance(CustomPackageInstallJournal.Stage.STAGED);
        ArduinoArtifactBatchStager.StagedArtifact artifact = fakeStaged("tool", archive, bytes.length);
        ArduinoArtifactBatchStager.Result batch = fakeBatch(Collections.singletonList(artifact));
        try {
            ArduinoArtifactBatchValidator.validate(batch, journal);
            fail("Expected unsupported format rejection");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("Unsupported"));
        }
        assertEquals(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED, journal.read().stage);
    }

    @Test public void rejectsSameSizeArchiveMutationByDigest() throws Exception {
        File root = Files.createTempDirectory("apide-validator-digest").toFile();
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        File archive = new File(staging, "platform.zip");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("platform/boards.txt"));
            zip.write("test".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        ArduinoArtifactBatchStager.StagedArtifact artifact =
                fakeStaged("platform", archive, archive.length());
        try (java.io.RandomAccessFile file = new java.io.RandomAccessFile(archive, "rw")) {
            file.seek(archive.length() - 1);
            int lastByte = file.read();
            file.seek(archive.length() - 1);
            file.write(lastByte ^ 0x01);
        }
        CustomPackageInstallJournal journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
        journal.begin("example", "1.0", new File(root, "staging"), new File(root, "installed"));
        journal.advance(CustomPackageInstallJournal.Stage.STAGED);
        try {
            ArduinoArtifactBatchValidator.validate(fakeBatch(Collections.singletonList(artifact)), journal);
            fail("Expected modified archive to be rejected");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("SHA-256"));
        }
        assertEquals(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED, journal.read().stage);
    }

    @Test public void rejectsArchiveOutsideTransactionStaging() throws Exception {
        File root = Files.createTempDirectory("apide-validator-outside").toFile();
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        File archive = new File(root, "outside.zip");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("platform/boards.txt"));
            zip.write("test".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        CustomPackageInstallJournal journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
        journal.begin("example", "1.0", staging, new File(root, "installed"));
        journal.advance(CustomPackageInstallJournal.Stage.STAGED);
        ArduinoArtifactBatchStager.Result batch = fakeBatch(Collections.singletonList(
                fakeStaged("platform", archive, archive.length())));
        try {
            ArduinoArtifactBatchValidator.validate(batch, journal);
            fail("Expected external archive to be rejected");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("staging directory"));
        }
        assertEquals(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED, journal.read().stage);
    }

    @Test public void acceptsSmallSafeZipAndAdvancesJournal() throws Exception {
        File root = Files.createTempDirectory("apide-validator-zip").toFile();
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        File archive = new File(staging, "platform.zip");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("platform/boards.txt"));
            zip.write("test".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        CustomPackageInstallJournal journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
        journal.begin("example", "1.0", new File(root, "staging"), new File(root, "installed"));
        journal.advance(CustomPackageInstallJournal.Stage.STAGED);
        ArduinoArtifactBatchStager.Result batch = fakeBatch(Collections.singletonList(
                fakeStaged("platform", archive, archive.length())));
        ArduinoArtifactBatchValidator.Result result = ArduinoArtifactBatchValidator.validate(batch, journal);
        assertEquals(1, result.artifacts.size());
        assertEquals(1, result.artifacts.get(0).fileCount);
        assertEquals(CustomPackageInstallJournal.Stage.VALIDATED, journal.read().stage);
    }

    private static ArduinoArtifactBatchStager.StagedArtifact fakeStaged(String id, File file, long size)
            throws Exception {
        java.lang.reflect.Constructor<ArduinoArtifactBatchStager.StagedArtifact> constructor =
                ArduinoArtifactBatchStager.StagedArtifact.class.getDeclaredConstructor(
                        String.class, File.class, long.class, String.class);
        constructor.setAccessible(true);
        return constructor.newInstance(id, file, size, ArduinoArtifactDownloader.hashFile(file));
    }

    private static ArduinoArtifactBatchStager.Result fakeBatch(
            java.util.List<ArduinoArtifactBatchStager.StagedArtifact> artifacts) throws Exception {
        java.lang.reflect.Constructor<ArduinoArtifactBatchStager.Result> constructor =
                ArduinoArtifactBatchStager.Result.class.getDeclaredConstructor(java.util.List.class,
                        CustomPackageInstallJournal.Stage.class);
        constructor.setAccessible(true);
        return constructor.newInstance(artifacts, CustomPackageInstallJournal.Stage.STAGED);
    }
}

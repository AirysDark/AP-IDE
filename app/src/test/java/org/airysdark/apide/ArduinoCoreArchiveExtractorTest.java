package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

public class ArduinoCoreArchiveExtractorTest {
    @Test public void extractsValidatedZipIntoIsolatedStagingDirectory() throws Exception {
        Fixture fixture = new Fixture("apide-core-extract");
        ArduinoArtifactBatchValidator.Result validated =
                ArduinoArtifactBatchValidator.validate(fixture.batch, fixture.journal);
        ArduinoCoreArchiveExtractor.Result result = ArduinoCoreArchiveExtractor.extractValidatedBatch(
                fixture.batch, validated, fixture.journal, new File(fixture.root, "staging/extracted"));
        assertEquals(1, result.extractedDirectories.size());
        File output = new File(result.extractedDirectories.get(0), "platform/boards.txt");
        assertTrue(output.isFile());
        assertEquals("board data", new String(Files.readAllBytes(output.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(CustomPackageInstallJournal.Stage.EXTRACTED, fixture.journal.read().stage);
        assertFalse(new File(fixture.root, "installed/platform/boards.txt").exists());
    }

    @Test public void rejectsExtractionRootOutsideTransactionStaging() throws Exception {
        Fixture fixture = new Fixture("apide-core-extract-path");
        ArduinoArtifactBatchValidator.Result validated =
                ArduinoArtifactBatchValidator.validate(fixture.batch, fixture.journal);
        try {
            ArduinoCoreArchiveExtractor.extractValidatedBatch(fixture.batch, validated, fixture.journal,
                    new File(fixture.root, "unrelated-extraction"));
            fail("Expected extraction path to be rejected");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("staging directory"));
        }
        assertEquals(CustomPackageInstallJournal.Stage.VALIDATED, fixture.journal.read().stage);
    }

    @Test public void rejectsArchiveMutationAfterValidationAndRequiresRollback() throws Exception {
        Fixture fixture = new Fixture("apide-core-mutation");
        ArduinoArtifactBatchValidator.Result validated =
                ArduinoArtifactBatchValidator.validate(fixture.batch, fixture.journal);
        try (RandomAccessFile file = new RandomAccessFile(fixture.archive, "rw")) {
            long position = fixture.archive.length() - 1;
            file.seek(position);
            int value = file.read();
            file.seek(position);
            file.write(value ^ 1);
        }
        try {
            ArduinoCoreArchiveExtractor.extractValidatedBatch(fixture.batch, validated, fixture.journal,
                    new File(fixture.root, "staging/extracted"));
            fail("Expected post-validation digest mismatch");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("SHA-256"));
        }
        assertEquals(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED, fixture.journal.read().stage);
    }

    private static final class Fixture {
        final File root;
        final File archive;
        final CustomPackageInstallJournal journal;
        final ArduinoArtifactBatchStager.Result batch;

        Fixture(String prefix) throws Exception {
            root = Files.createTempDirectory(prefix).toFile();
            File staging = new File(root, "staging");
            assertTrue(staging.mkdirs());
            archive = new File(staging, "platform.zip");
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive))) {
                zip.putNextEntry(new ZipEntry("platform/boards.txt"));
                zip.write("board data".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
            journal.begin("example", "1.0", new File(root, "staging"), new File(root, "installed"));
            journal.advance(CustomPackageInstallJournal.Stage.STAGED);
            ArduinoArtifactBatchStager.StagedArtifact artifact = fakeStaged(archive);
            batch = fakeBatch(artifact);
        }

        private static ArduinoArtifactBatchStager.StagedArtifact fakeStaged(File file) throws Exception {
            java.lang.reflect.Constructor<ArduinoArtifactBatchStager.StagedArtifact> constructor =
                    ArduinoArtifactBatchStager.StagedArtifact.class.getDeclaredConstructor(
                            String.class, File.class, long.class, String.class);
            constructor.setAccessible(true);
            return constructor.newInstance("platform", file, file.length(),
                    ArduinoArtifactDownloader.hashFile(file));
        }

        private static ArduinoArtifactBatchStager.Result fakeBatch(
                ArduinoArtifactBatchStager.StagedArtifact artifact) throws Exception {
            java.lang.reflect.Constructor<ArduinoArtifactBatchStager.Result> constructor =
                    ArduinoArtifactBatchStager.Result.class.getDeclaredConstructor(java.util.List.class,
                            CustomPackageInstallJournal.Stage.class);
            constructor.setAccessible(true);
            return constructor.newInstance(Collections.singletonList(artifact),
                    CustomPackageInstallJournal.Stage.STAGED);
        }
    }
}

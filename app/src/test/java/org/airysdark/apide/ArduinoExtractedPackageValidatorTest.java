package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

public class ArduinoExtractedPackageValidatorTest {
    @Test public void acceptsBoundedPlatformTreeAndKeepsJournalExtracted() throws Exception {
        Fixture fixture = new Fixture(true);
        ArduinoArtifactBatchValidator.Result validated =
                ArduinoArtifactBatchValidator.validate(fixture.batch, fixture.journal);
        ArduinoCoreArchiveExtractor.Result extracted = ArduinoCoreArchiveExtractor.extractValidatedBatch(
                fixture.batch, validated, fixture.journal, new File(fixture.root, "staging/extracted"));
        ArduinoExtractedPackageValidator.Result result =
                ArduinoExtractedPackageValidator.validate(fixture.batch, extracted, fixture.journal);
        assertEquals(1, result.packages.size());
        assertNotNull(result.packages.get(0).platformMetadata);
        assertEquals(CustomPackageInstallJournal.Stage.EXTRACTED, fixture.journal.read().stage);
    }

    @Test public void rejectsMissingPlatformMetadataAndRequiresRollback() throws Exception {
        Fixture fixture = new Fixture(false);
        ArduinoArtifactBatchValidator.Result validated =
                ArduinoArtifactBatchValidator.validate(fixture.batch, fixture.journal);
        ArduinoCoreArchiveExtractor.Result extracted = ArduinoCoreArchiveExtractor.extractValidatedBatch(
                fixture.batch, validated, fixture.journal, new File(fixture.root, "staging/extracted"));
        try {
            ArduinoExtractedPackageValidator.validate(fixture.batch, extracted, fixture.journal);
            fail("Expected platform metadata rejection");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("platform.txt"));
        }
        assertEquals(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED, fixture.journal.read().stage);
        assertFalse(extracted.extractedDirectories.get(0).exists());
    }

    private static final class Fixture {
        final File root;
        final CustomPackageInstallJournal journal;
        final ArduinoArtifactBatchStager.Result batch;

        Fixture(boolean includePlatformMetadata) throws Exception {
            root = Files.createTempDirectory("apide-layout-validator").toFile();
            File staging = new File(root, "staging");
            assertTrue(staging.mkdirs());
            File archive = new File(staging, "platform.zip");
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive))) {
                zip.putNextEntry(new ZipEntry("platform/boards.txt"));
                zip.write("board data".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zip.closeEntry();
                if (includePlatformMetadata) {
                    zip.putNextEntry(new ZipEntry("platform/platform.txt"));
                    zip.write("name=Test platform\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    zip.closeEntry();
                }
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
            return constructor.newInstance("platform-test-1.0", file, file.length(),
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

package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

public class ArduinoCorePreparationPipelineTest {
    @Test public void preparesStagedPlatformWithoutInstallingIt() throws Exception {
        File root = Files.createTempDirectory("apide-pipeline").toFile();
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        File archive = new File(staging, "platform.zip");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("platform/platform.txt"));
            zip.write("name=Example Platform\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("platform/boards.txt"));
            zip.write("example.name=Example\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        CustomPackageInstallJournal journal =
                new CustomPackageInstallJournal(new File(root, "journal.properties"));
        journal.begin("example", "1.0.0", staging, new File(root, "installed"));
        journal.advance(CustomPackageInstallJournal.Stage.STAGED);

        Constructor<ArduinoArtifactBatchStager.StagedArtifact> artifactConstructor =
                ArduinoArtifactBatchStager.StagedArtifact.class.getDeclaredConstructor(
                        String.class, File.class, long.class, String.class);
        artifactConstructor.setAccessible(true);
        ArduinoArtifactBatchStager.StagedArtifact artifact = artifactConstructor.newInstance(
                "platform-example-1.0.0", archive, archive.length(),
                ArduinoArtifactDownloader.hashFile(archive));
        Constructor<ArduinoArtifactBatchStager.Result> resultConstructor =
                ArduinoArtifactBatchStager.Result.class.getDeclaredConstructor(
                        java.util.List.class, CustomPackageInstallJournal.Stage.class);
        resultConstructor.setAccessible(true);
        ArduinoArtifactBatchStager.Result staged = resultConstructor.newInstance(
                Collections.singletonList(artifact), CustomPackageInstallJournal.Stage.STAGED);

        ArduinoCorePreparationPipeline.Result result = ArduinoCorePreparationPipeline.prepare(
                staged, journal, new File(staging, "extracted"));

        assertEquals(1, result.validatedArchives.artifacts.size());
        assertEquals(1, result.extractedArchives.extractedDirectories.size());
        assertEquals(1, result.packageReports.packages.size());
        assertNotNull(result.packageReports.packages.get(0).platformMetadata);
        assertEquals(CustomPackageInstallJournal.Stage.EXTRACTED, journal.read().stage);
        assertFalse(new File(root, "installed").exists());
    }

    @Test public void refusesToStartUnlessBatchIsStaged() throws Exception {
        File root = Files.createTempDirectory("apide-pipeline-state").toFile();
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        CustomPackageInstallJournal journal =
                new CustomPackageInstallJournal(new File(root, "journal.properties"));
        journal.begin("example", "1.0.0", staging, new File(root, "installed"));
        try {
            ArduinoCorePreparationPipeline.prepare(null, journal, new File(staging, "extracted"));
            fail("Expected missing STAGED transaction to be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("required"));
        }
        assertEquals(CustomPackageInstallJournal.Stage.PREPARED, journal.read().stage);
    }
    @Test public void rejectsDuplicateArtifactIdsAndMarksRollbackRequired() throws Exception {
        File root = Files.createTempDirectory("apide-pipeline-duplicates").toFile();
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        File archive = new File(staging, "platform.zip");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("platform/platform.txt"));
            zip.write("name=Example Platform\\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        CustomPackageInstallJournal journal =
                new CustomPackageInstallJournal(new File(root, "journal.properties"));
        journal.begin("example", "1.0.0", staging, new File(root, "installed"));
        journal.advance(CustomPackageInstallJournal.Stage.STAGED);

        Constructor<ArduinoArtifactBatchStager.StagedArtifact> artifactConstructor =
                ArduinoArtifactBatchStager.StagedArtifact.class.getDeclaredConstructor(
                        String.class, File.class, long.class, String.class);
        artifactConstructor.setAccessible(true);
        String digest = ArduinoArtifactDownloader.hashFile(archive);
        ArduinoArtifactBatchStager.StagedArtifact first = artifactConstructor.newInstance(
                "duplicate-id", archive, archive.length(), digest);
        ArduinoArtifactBatchStager.StagedArtifact second = artifactConstructor.newInstance(
                "duplicate-id", archive, archive.length(), digest);
        Constructor<ArduinoArtifactBatchStager.Result> resultConstructor =
                ArduinoArtifactBatchStager.Result.class.getDeclaredConstructor(
                        java.util.List.class, CustomPackageInstallJournal.Stage.class);
        resultConstructor.setAccessible(true);
        ArduinoArtifactBatchStager.Result staged = resultConstructor.newInstance(
                java.util.Arrays.asList(first, second), CustomPackageInstallJournal.Stage.STAGED);

        try {
            ArduinoCorePreparationPipeline.prepare(staged, journal, new File(staging, "extracted"));
            fail("Expected duplicate artifact IDs to be rejected");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("duplicate artifact ID"));
        }
        assertEquals(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED, journal.read().stage);
        assertFalse(new File(root, "installed").exists());
    }

}

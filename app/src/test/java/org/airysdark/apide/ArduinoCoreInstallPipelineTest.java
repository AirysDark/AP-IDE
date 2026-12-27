package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

public class ArduinoCoreInstallPipelineTest {
    @Test public void installsValidatedPlatformAndPersistsInventory() throws Exception {
        Fixture f = new Fixture();
        try {
            ArduinoCorePreparationPipeline.Result prepared =
                    ArduinoCorePreparationPipeline.prepare(f.staged, f.journal, new File(f.staging, "extracted"));
            ArduinoCoreInstallPipeline.Result installed = ArduinoCoreInstallPipeline.install(
                    f.platform, f.staged, prepared, f.journal, f.inventory, f.coreRoot);

            assertEquals("example:avr", installed.packageId);
            assertEquals("1.0.0", installed.version);
            assertTrue(new File(installed.installedDirectory, "platform.txt").isFile());
            assertEquals(CustomPackageInstallJournal.Stage.COMMITTED, f.journal.read().stage);
            List<ArduinoCoreInventory.Entry> entries = new ArduinoCoreInventory(
                    f.coreRoot, f.registry).list();
            assertEquals(1, entries.size());
            assertEquals("example:avr", entries.get(0).packageId);
            assertEquals("1.0.0", entries.get(0).version);
            assertEquals("avr", entries.get(0).architecture);
            assertTrue(entries.get(0).enabled);
            // Only the platform is inventoried; any tool archives remain staged separately.
            assertEquals(installed.installedDirectory.getCanonicalPath(), entries.get(0).directory);
        } finally { f.delete(); }
    }

    @Test public void refusesInstallationWhenPlatformIdentityDoesNotMatchJournal() throws Exception {
        Fixture f = new Fixture();
        try {
            ArduinoCorePreparationPipeline.Result prepared =
                    ArduinoCorePreparationPipeline.prepare(f.staged, f.journal, new File(f.staging, "extracted"));
            ArduinoPlatformCatalog.PlatformVersion other = parsePlatform("other", "1.0.0");
            try {
                ArduinoCoreInstallPipeline.install(other, f.staged, prepared, f.journal, f.inventory, f.coreRoot);
                fail("Mismatched platform identity was accepted");
            } catch (java.io.IOException expected) {
                assertTrue(expected.getMessage().contains("does not match"));
            }
            assertEquals(CustomPackageInstallJournal.Stage.EXTRACTED, f.journal.read().stage);
            assertTrue(f.staging.isDirectory());
            assertTrue(f.coreRoot.exists() == false);
        } finally { f.delete(); }
    }

    private static final class Fixture {
        final File root, staging, coreRoot, registry, archive;
        final CustomPackageInstallJournal journal;
        final ArduinoCoreInventory inventory;
        final ArduinoPlatformCatalog.PlatformVersion platform;
        final ArduinoArtifactBatchStager.Result staged;

        Fixture() throws Exception {
            root = Files.createTempDirectory("apide-core-install").toFile();
            staging = new File(root, "staging");
            coreRoot = new File(root, "cores");
            registry = new File(root, "core-inventory.properties");
            assertTrue(staging.mkdirs());
            archive = new File(staging, "platform.zip");
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive))) {
                zip.putNextEntry(new ZipEntry("wrapper/platform.txt"));
                zip.write("name=Example Core\n".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry("wrapper/boards.txt"));
                zip.write("example.name=Example Board\n".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            platform = parsePlatform("example", "1.0.0");
            journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
            journal.begin("example", "1.0.0", staging, new File(coreRoot, "example-avr-1.0.0"));
            journal.advance(CustomPackageInstallJournal.Stage.STAGED);
            Constructor<ArduinoArtifactBatchStager.StagedArtifact> artifactConstructor =
                    ArduinoArtifactBatchStager.StagedArtifact.class.getDeclaredConstructor(
                            String.class, File.class, long.class, String.class);
            artifactConstructor.setAccessible(true);
            ArduinoArtifactBatchStager.StagedArtifact artifact = artifactConstructor.newInstance(
                    "platform-example-core-1.0.0", archive, archive.length(),
                    ArduinoArtifactDownloader.hashFile(archive));
            Constructor<ArduinoArtifactBatchStager.Result> resultConstructor =
                    ArduinoArtifactBatchStager.Result.class.getDeclaredConstructor(
                            List.class, CustomPackageInstallJournal.Stage.class);
            resultConstructor.setAccessible(true);
            staged = resultConstructor.newInstance(Collections.singletonList(artifact),
                    CustomPackageInstallJournal.Stage.STAGED);
            inventory = new ArduinoCoreInventory(coreRoot, registry);
        }

        void delete() throws Exception { deleteTree(root); }
    }

    private static ArduinoPlatformCatalog.PlatformVersion parsePlatform(String packageName, String version)
            throws Exception {
        String json = "{\"packages\":[{\"name\":\"" + packageName
                + "\",\"platforms\":[{\"name\":\"Example Core\",\"version\":\"" + version
                + "\",\"architecture\":\"avr\",\"url\":\"https://example.com/core.zip\","
                + "\"checksum\":\"SHA-256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\","
                + "\"size\":123,\"boards\":[{\"name\":\"Example Board\"}],\"toolsDependencies\":[]}]}]}";
        return ArduinoPlatformCatalog.parse(Collections.singletonList(json)).get(0);
    }

    private static void deleteTree(File file) throws Exception {
        if (!file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        Files.deleteIfExists(file.toPath());
    }
}

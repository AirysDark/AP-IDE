package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import static org.junit.Assert.*;

public class ArduinoArtifactBatchStagerTest {
    @Test public void rejectsNullInputsBeforeCreatingTransaction() throws Exception {
        File root = Files.createTempDirectory("apide-batch").toFile();
        CustomPackageInstallJournal journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
        try {
            ArduinoArtifactBatchStager.stage(null, null, root, new File(root, "installed"), journal);
            fail("Expected invalid inputs");
        } catch (IllegalArgumentException expected) { }
        assertNull(journal.read());
    }

    @Test public void rejectsUnresolvedToolsBeforeCreatingTransaction() throws Exception {
        File root = Files.createTempDirectory("apide-batch-unresolved").toFile();
        CustomPackageInstallJournal journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
        ArduinoPlatformCatalog.PlatformVersion platform = ArduinoPlatformCatalog.parse(Collections.singletonList(
                "{\"packages\":[{\"name\":\"example\",\"platforms\":[{\"name\":\"Board\",\"version\":\"1.0\",\"architecture\":\"avr\",\"url\":\"https://example.test/board.zip\",\"checksum\":\"SHA-256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"size\":10,\"toolsDependencies\":[{\"packager\":\"vendor\",\"name\":\"compiler\",\"version\":\"1.0\"}]}]}]}")).get(0);
        ArduinoToolDependencyResolver.Resolution resolution = ArduinoToolDependencyResolver.resolve(
                platform, Collections.singletonList("{\"packages\":[]}"), "linux_aarch64");
        try {
            ArduinoArtifactBatchStager.stage(platform, resolution, root, new File(root, "installed"), journal);
            fail("Expected unresolved tool rejection");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("unresolved"));
        }
        assertNull(journal.read());
    }

    @Test public void detectsNormalizedArtifactIdCollisions() {
        assertFalse(ArduinoArtifactBatchStager.hasUniqueArtifactIds(
                java.util.Arrays.asList("tool-vendor-compiler-1.0-linux", "tool-vendor-compiler-1.0-linux")));
        assertTrue(ArduinoArtifactBatchStager.hasUniqueArtifactIds(
                java.util.Arrays.asList("platform-example-board-1.0", "tool-vendor-compiler-1.0-linux")));
        assertFalse(ArduinoArtifactBatchStager.hasUniqueArtifactIds(null));
    }
}

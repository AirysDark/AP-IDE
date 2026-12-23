package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import static org.junit.Assert.*;

public class ArduinoArtifactDownloaderTest {
    @Test public void rejectsUnsafeIdsAndLimitsBeforeNetwork() throws Exception {
        File root = Files.createTempDirectory("apide-artifact-test").toFile();
        ArduinoArtifactMetadata metadata = ArduinoArtifactMetadata.parse(
                "https://example.test/a.zip",
                "SHA-256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", 12);
        try {
            ArduinoArtifactDownloader.download(root, "../escape", metadata, 100,
                    url -> { throw new AssertionError("Network must not be opened"); });
            fail("Expected invalid artifact ID");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Artifact ID"));
        }
        try {
            ArduinoArtifactDownloader.download(root, "core", metadata, 10,
                    url -> { throw new AssertionError("Network must not be opened"); });
            fail("Expected size rejection");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("safety limit"));
        }
    }

    @Test public void rejectsNullInputs() throws Exception {
        try {
            ArduinoArtifactDownloader.download(null, "core", null, 10,
                    url -> { throw new AssertionError("Network must not be opened"); });
            fail("Expected invalid input");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}

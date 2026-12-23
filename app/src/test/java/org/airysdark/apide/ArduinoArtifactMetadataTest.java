package org.airysdark.apide;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArduinoArtifactMetadataTest {
    private static final String HASH =
            "SHA-256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    @Test public void acceptsAndNormalizesValidMetadata() {
        ArduinoArtifactMetadata metadata = ArduinoArtifactMetadata.parse(
                "https://example.test/core.tar.bz2", HASH, 12345);
        assertNotNull(metadata);
        assertEquals("a".repeat(64), metadata.sha256);
        assertEquals(12345, metadata.sizeBytes);
    }

    @Test public void rejectsHttpCredentialsFragmentsAndBadHashes() {
        assertNull(ArduinoArtifactMetadata.parse("http://example.test/core.zip", HASH, 10));
        assertNull(ArduinoArtifactMetadata.parse("https://user:pass@example.test/core.zip", HASH, 10));
        assertNull(ArduinoArtifactMetadata.parse("https://example.test/core.zip#fragment", HASH, 10));
        assertNull(ArduinoArtifactMetadata.parse("https://example.test/core.zip", "SHA-1:deadbeef", 10));
    }

    @Test public void rejectsMissingUrlChecksumAndNonPositiveSize() {
        assertNull(ArduinoArtifactMetadata.parse("", HASH, 10));
        assertNull(ArduinoArtifactMetadata.parse("https://example.test/core.zip", "", 10));
        assertNull(ArduinoArtifactMetadata.parse("https://example.test/core.zip", HASH, 0));
        assertNull(ArduinoArtifactMetadata.parse("https://example.test/core.zip", HASH, -1));
    }
}

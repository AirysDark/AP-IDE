package org.airysdark.apide;

import org.junit.Test;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.Assert.*;

public class ArduinoBuildManifestTest {
    private ArduinoBuildManifest create(Map<String, String> libs) {
        return ArduinoBuildManifest.create("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "arduino:avr:uno", "arduino", "1.8.6", "avr", libs);
    }

    @Test public void sameInputsProduceSameFingerprint() {
        Map<String, String> a = new LinkedHashMap<>();
        a.put("Wire", "1.0.2"); a.put("SPI", "1.0.1");
        Map<String, String> b = new LinkedHashMap<>();
        b.put("SPI", "1.0.1"); b.put("Wire", "1.0.2");
        assertEquals(create(a).fingerprint, create(b).fingerprint);
    }

    @Test public void libraryVersionChangesFingerprint() {
        Map<String, String> a = new LinkedHashMap<>(); a.put("Wire", "1.0.1");
        Map<String, String> b = new LinkedHashMap<>(); b.put("Wire", "1.0.2");
        assertNotEquals(create(a).fingerprint, create(b).fingerprint);
    }

    @Test public void missingBoardIsRejected() {
        ArduinoBuildManifest result = ArduinoBuildManifest.create(
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "", "arduino", "1.8.6", "avr", null);
        assertFalse(result.valid);
        assertTrue(result.message.contains("board"));
    }

    @Test public void invalidSourceFingerprintIsRejected() {
        assertFalse(ArduinoBuildManifest.create("not-a-hash", "arduino:avr:uno",
                "arduino", "1.8.6", "avr", null).valid);
    }
}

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
    @Test public void coreVersionChangesFingerprint() {
        String source = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        ArduinoBuildManifest first = ArduinoBuildManifest.create(source, "arduino:avr:uno",
                "arduino", "1.8.6", "avr", null);
        ArduinoBuildManifest second = ArduinoBuildManifest.create(source, "arduino:avr:uno",
                "arduino", "1.8.7", "avr", null);
        assertTrue(first.valid);
        assertTrue(second.valid);
        assertNotEquals(first.fingerprint, second.fingerprint);
    }

    @Test public void duplicateLibraryNamesIgnoringCaseAreRejected() {
        Map<String, String> libs = new LinkedHashMap<>();
        libs.put("Wire", "1.0.0");
        libs.put("wire", "1.0.1");
        ArduinoBuildManifest result = create(libs);
        assertFalse(result.valid);
        assertTrue(result.message.toLowerCase().contains("duplicate"));
    }

    @Test public void malformedCoreIdentityIsRejected() {
        ArduinoBuildManifest result = ArduinoBuildManifest.create(
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "arduino:avr:uno", "arduino", "1.8.6/unsafe", "avr", null);
        assertFalse(result.valid);
    }


    @Test public void jsonExportIsStableAndIncludesPinnedInputs() {
        Map<String, String> libs = new LinkedHashMap<>();
        libs.put("Wire", "1.0.2");
        ArduinoBuildManifest manifest = create(libs);
        assertTrue(manifest.valid);
        String json = manifest.toJson();
                assertTrue(json.contains("\"formatVersion\": 1"));
        assertFalse(json.contains("\"sourceFiles\""));
        assertTrue(json.contains("arduino:avr:uno"));
        assertTrue(json.contains("Wire"));
        assertTrue(json.contains(manifest.fingerprint));
        assertEquals(json, create(libs).toJson());
    }


    @Test public void sourceFilesAreExportedAndAffectManifestFingerprint() {
        String source = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        ArduinoBuildManifest one = ArduinoBuildManifest.create(source, "arduino:avr:uno",
                "arduino", "1.8.6", "avr", null, java.util.Arrays.asList("Main.ino", "Pins.h"));
        ArduinoBuildManifest two = ArduinoBuildManifest.create(source, "arduino:avr:uno",
                "arduino", "1.8.6", "avr", null, java.util.Arrays.asList("Main.ino"));
        assertTrue(one.valid);
                assertTrue(one.toJson().contains("\"formatVersion\": 2"));
        assertTrue(one.toJson().contains("\"sourceFiles\""));
        assertTrue(one.toJson().contains("Pins.h"));
        assertNotEquals(one.fingerprint, two.fingerprint);
    }

    @Test public void sourceFilesRejectTraversalAndCaseInsensitiveDuplicates() {
        String source = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        assertFalse(ArduinoBuildManifest.create(source, "arduino:avr:uno",
                "arduino", "1.8.6", "avr", null, java.util.Arrays.asList("../Main.ino")).valid);
        assertFalse(ArduinoBuildManifest.create(source, "arduino:avr:uno",
                "arduino", "1.8.6", "avr", null, java.util.Arrays.asList("Main.ino", "main.ino")).valid);
    }


    @Test public void sourceFilenameOrderDoesNotChangeManifestFingerprint() {
        String source = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        ArduinoBuildManifest first = ArduinoBuildManifest.create(source, "arduino:avr:uno",
                "arduino", "1.8.6", "avr", null, java.util.Arrays.asList("Zed.h", "Main.ino", "Pins.cpp"));
        ArduinoBuildManifest second = ArduinoBuildManifest.create(source, "arduino:avr:uno",
                "arduino", "1.8.6", "avr", null, java.util.Arrays.asList("Pins.cpp", "Zed.h", "Main.ino"));
        assertTrue(first.valid);
        assertTrue(second.valid);
        assertEquals(first.fingerprint, second.fingerprint);
        assertEquals(java.util.Arrays.asList("Main.ino", "Pins.cpp", "Zed.h"), first.sourceFiles);
    }

    @Test public void sourceFilesRejectUnsupportedExtensionsAndExtensionlessNames() {
        String source = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        assertFalse(ArduinoBuildManifest.create(source, "arduino:avr:uno",
                "arduino", "1.8.6", "avr", null, java.util.Arrays.asList("notes.txt")).valid);
        assertFalse(ArduinoBuildManifest.create(source, "arduino:avr:uno",
                "arduino", "1.8.6", "avr", null, java.util.Arrays.asList("Main")).valid);
        assertTrue(ArduinoBuildManifest.create(source, "arduino:avr:uno",
                "arduino", "1.8.6", "avr", null,
                java.util.Arrays.asList("Main.ino", "Pins.h", "Driver.cpp", "Types.hpp",
                        "legacy.c", "compat.cc", "module.cxx")).valid);
    }

    @Test public void sourceFilenameListMustNotBeEmpty() {
        String source = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        ArduinoBuildManifest result = ArduinoBuildManifest.create(source, "arduino:avr:uno",
                "arduino", "1.8.6", "avr", null, java.util.Collections.<String>emptyList());
        assertFalse(result.valid);
    }

    @Test public void invalidManifestCannotBeExported() {
        ArduinoBuildManifest invalid = ArduinoBuildManifest.create(
                "bad", "arduino:avr:uno", "arduino", "1.8.6", "avr", null);
        try {
            invalid.toJson();
            fail("Expected invalid manifest export to fail");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("invalid"));
        }
    }

    @Test public void jsonExportEscapesQuotesAndBackslashesInLibraryNames() {
        Map<String, String> libs = new LinkedHashMap<>();
        libs.put("Wire\"Compat", "1.0\\test");
        ArduinoBuildManifest manifest = create(libs);
        assertTrue(manifest.valid);
        String json = manifest.toJson();
        assertTrue(json.contains("Wire\\\"Compat"));
        assertTrue(json.contains("1.0\\\\test"));
    }
}

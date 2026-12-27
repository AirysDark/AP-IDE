package org.airysdark.apide;

import org.junit.Test;
import static org.junit.Assert.*;

public class BoardProfileCatalogTest {
    @Test
    public void newestCoreVersionComparisonUsesNumericSegmentsAndPrefersStableRelease() {
        assertTrue(MainActivity.compareCoreVersions("3.10.0", "3.9.9") > 0);
        assertTrue(MainActivity.compareCoreVersions("1.2.3", "1.2.3-rc1") > 0);
        assertTrue(MainActivity.compareCoreVersions("2.0.0-rc2", "2.0.0-rc1") > 0);
        assertEquals(0, MainActivity.compareCoreVersions("1.02.0", "1.2.0"));
    }

    @Test
    public void esp32FamilyModelsAreSeparatedByChipVariant() {
        assertTrue(MainActivity.isBoardModelInCategory("ESP32", "Adafruit ESP32 Feather"));
        assertFalse(MainActivity.isBoardModelInCategory("ESP32", "XIAO ESP32-C3"));
        assertFalse(MainActivity.isBoardModelInCategory("ESP32", "ESP32-S3 DevKit"));
        assertTrue(MainActivity.isBoardModelInCategory("ESP32C3", "XIAO ESP32-C3"));
        assertTrue(MainActivity.isBoardModelInCategory("ESP32C6", "ESP32-C6 DevKit"));
        assertTrue(MainActivity.isBoardModelInCategory("ESP32S2", "ESP32-S2 Saola"));
        assertTrue(MainActivity.isBoardModelInCategory("ESP32S3", "ESP32-S3 DevKit"));
        assertFalse(MainActivity.isBoardModelInCategory("ESP32C3", "Adafruit ESP32 Feather"));
    }

    @Test
    public void mapsClassicUnoToAvrCore() {
        BoardProfileCatalog.Profile profile = BoardProfileCatalog.find("Arduino Uno");
        assertEquals("avr", profile.architecture);
        assertEquals("arduino:avr", profile.corePackage);
    }

    @Test
    public void mapsUnoR4ToRenesasCoreRatherThanClassicAvr() {
        BoardProfileCatalog.Profile profile = BoardProfileCatalog.find("Arduino Uno R4");
        assertEquals("renesas_uno", profile.architecture);
        assertEquals("arduino:renesas_uno", profile.corePackage);
    }

    @Test
    public void mapsEsp32AndEsp8266ToDifferentPackages() {
        assertEquals("esp32:esp32", BoardProfileCatalog.find("ESP32").corePackage);
        assertEquals("esp8266:esp8266", BoardProfileCatalog.find("ESP8266").corePackage);
    }

    @Test
    public void exposesRequestedArduinoDroidStyleBoardCategories() {
        java.util.List<String> names = java.util.Arrays.asList(BoardProfileCatalog.displayNames());
        for (String expected : new String[] {
                "Arduino", "Arduino Due", "Arduino R4", "Digistump", "ESP32",
                "ESP32C3", "ESP32C6", "ESP32S2", "ESP32S3", "ESP8266", "MiniCore"
        }) {
            assertTrue("Missing Board Type category: " + expected, names.contains(expected));
        }
        assertEquals("esp32", BoardProfileCatalog.find("ESP32C3").architecture);
        assertEquals("esp8266", BoardProfileCatalog.find("ESP8266").architecture);
    }

    @Test
    public void unknownBoardFallsBackToNotSelected() {
        assertEquals("Not selected", BoardProfileCatalog.find("unsupported").displayName);
        assertEquals("", BoardProfileCatalog.find("unsupported").corePackage);
    }

    @Test
    public void filtersCoreVersionsByExactPackageAndArchitecture() throws Exception {
        String index = "{\"packages\":["
                + "{\"name\":\"arduino\",\"platforms\":["
                + "{\"name\":\"Arduino AVR Boards\",\"version\":\"1.8.6\",\"architecture\":\"avr\"},"
                + "{\"name\":\"Renesas Boards\",\"version\":\"1.0.0\",\"architecture\":\"renesas_uno\"}]},"
                + "{\"name\":\"esp32\",\"platforms\":["
                + "{\"name\":\"ESP32 Arduino\",\"version\":\"3.0.0\",\"architecture\":\"esp32\"}]}]}";
        java.util.List<ArduinoPlatformCatalog.PlatformVersion> platforms =
                ArduinoPlatformCatalog.parse(java.util.Collections.singletonList(index));

        java.util.List<ArduinoPlatformCatalog.PlatformVersion> uno =
                BoardProfileCatalog.filterPlatforms(platforms, "Arduino Uno");
        assertEquals(1, uno.size());
        assertEquals("avr", uno.get(0).architecture);
        assertEquals("arduino", uno.get(0).packageId);

        java.util.List<ArduinoPlatformCatalog.PlatformVersion> unoR4 =
                BoardProfileCatalog.filterPlatforms(platforms, "Arduino Uno R4");
        assertEquals(1, unoR4.size());
        assertEquals("renesas_uno", unoR4.get(0).architecture);
    }

    @Test
    public void unmappedBoardLeavesCatalogueUnfiltered() throws Exception {
        String index = "{\"packages\":[{\"name\":\"custom\",\"platforms\":["
                + "{\"name\":\"Custom Core\",\"version\":\"1.2.3\",\"architecture\":\"custom\"}]}]}";
        java.util.List<ArduinoPlatformCatalog.PlatformVersion> platforms =
                ArduinoPlatformCatalog.parse(java.util.Collections.singletonList(index));
        assertEquals(platforms.size(),
                BoardProfileCatalog.filterPlatforms(platforms, "Not selected").size());
    }

    @Test
    public void customBoardIsResolvedFromPublishedPackageIndexMetadata() throws Exception {
        String index = "{\"packages\":[{\"name\":\"vendor\",\"platforms\":["
                + "{\"name\":\"Vendor Boards\",\"version\":\"2.4.0\",\"architecture\":\"vendor-mcu\","
                + "\"boards\":[{\"name\":\"Example Custom Board X\"}]},"
                + "{\"name\":\"Other Boards\",\"version\":\"1.0.0\",\"architecture\":\"other\","
                + "\"boards\":[{\"name\":\"Unrelated Board\"}]}]}]}";
        java.util.List<ArduinoPlatformCatalog.PlatformVersion> platforms =
                ArduinoPlatformCatalog.parse(java.util.Collections.singletonList(index));

        java.util.List<ArduinoPlatformCatalog.PlatformVersion> matching =
                BoardProfileCatalog.filterPlatforms(platforms, "Example Custom Board X");
        assertEquals(1, matching.size());
        assertEquals("vendor-mcu", matching.get(0).architecture);
        assertEquals("2.4.0", matching.get(0).version);
    }

    @Test
    public void dynamicBoardLookupIsCaseInsensitiveAndKeepsAllWhenIndexHasNoBoardMetadata() throws Exception {
        String index = "{\"packages\":[{\"name\":\"vendor\",\"platforms\":["
                + "{\"name\":\"Vendor Boards\",\"version\":\"2.4.0\",\"architecture\":\"vendor-mcu\","
                + "\"boards\":[{\"name\":\"Example Custom Board X\"}]},"
                + "{\"name\":\"Generic Core\",\"version\":\"1.0.0\",\"architecture\":\"generic\"}]}]}";
        java.util.List<ArduinoPlatformCatalog.PlatformVersion> platforms =
                ArduinoPlatformCatalog.parse(java.util.Collections.singletonList(index));
        assertEquals(1, BoardProfileCatalog.filterPlatforms(platforms, "example custom board x").size());
        assertEquals(platforms.size(), BoardProfileCatalog.filterPlatforms(platforms, "Unlisted Board").size());
    }

    @Test
    public void persistedCoreMustMatchNewBoardPackageAndArchitecture() {
        BoardProfileCatalog.Profile uno = BoardProfileCatalog.find("Arduino Uno");
        assertTrue(BoardProfileCatalog.matchesSelectedCore(uno, "arduino", "avr"));
        assertFalse(BoardProfileCatalog.matchesSelectedCore(uno, "arduino", "renesas_uno"));
        assertFalse(BoardProfileCatalog.matchesSelectedCore(uno, "esp32", "esp32"));
    }

    @Test
    public void unmappedBoardDoesNotClaimCompatibilityMapping() {
        assertFalse(BoardProfileCatalog.hasMappedCore(BoardProfileCatalog.find("Not selected")));
        assertTrue(BoardProfileCatalog.hasMappedCore(BoardProfileCatalog.find("Arduino Uno")));
    }
}

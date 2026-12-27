package org.airysdark.apide;

import org.json.JSONException;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class ArduinoPlatformCatalogTest {
    private static final String INDEX =
            "{\"packages\":[{\"name\":\"arduino\",\"maintainer\":\"Arduino\","
            + "\"platforms\":[{\"name\":\"Arduino AVR Boards\",\"version\":\"1.8.6\","
            + "\"architecture\":\"avr\",\"url\":\"https://downloads.example/avr.tar.bz2\","
            + "\"checksum\":\"SHA-256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\","
            + "\"size\":123456,\"boards\":[{\"name\":\"Arduino Uno\"}],"
            + "\"toolsDependencies\":[{\"packager\":\"arduino\",\"name\":\"avr-gcc\",\"version\":\"7.3.0-atmel3.6.1-arduino7\"}]}]}]}";

    @Test
    public void parsesPlatformVersionAndBoardNames() throws Exception {
        List<ArduinoPlatformCatalog.PlatformVersion> platforms =
                ArduinoPlatformCatalog.parse(Collections.singletonList(INDEX));
        assertEquals(1, platforms.size());
        ArduinoPlatformCatalog.PlatformVersion platform = platforms.get(0);
        assertEquals("arduino", platform.packageId);
        assertEquals("Arduino AVR Boards", platform.name);
        assertEquals("1.8.6", platform.version);
        assertEquals("avr", platform.architecture);
        assertEquals(Collections.singletonList("Arduino Uno"), platform.boards);
        assertTrue(platform.selectionKey().contains("1.8.6"));
        assertEquals(1, platform.toolDependencies.size());
        assertEquals("arduino", platform.toolDependencies.get(0).packageId);
        assertEquals("avr-gcc", platform.toolDependencies.get(0).name);
        assertEquals("7.3.0-atmel3.6.1-arduino7", platform.toolDependencies.get(0).version);
    }

    @Test
    public void validatesHttpsArchiveChecksumAndSize() throws Exception {
        ArduinoPlatformCatalog.PlatformVersion platform =
                ArduinoPlatformCatalog.parse(Collections.singletonList(INDEX)).get(0);
        assertTrue(ArduinoPlatformCatalog.isInstallMetadataComplete(platform));
    }

    @Test
    public void rejectsHttpOrMissingChecksumAsInstallMetadata() throws Exception {
        String insecure = INDEX.replace("https://downloads.example", "http://downloads.example");
        ArduinoPlatformCatalog.PlatformVersion platform =
                ArduinoPlatformCatalog.parse(Collections.singletonList(insecure)).get(0);
        assertFalse(ArduinoPlatformCatalog.isInstallMetadataComplete(platform));

        String noChecksum = INDEX.replace(
                "\"checksum\":\"SHA-256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",", "");
        platform = ArduinoPlatformCatalog.parse(Collections.singletonList(noChecksum)).get(0);
        assertFalse(ArduinoPlatformCatalog.isInstallMetadataComplete(platform));
    }

    @Test(expected = JSONException.class)
    public void rejectsIndexWithoutPackagesArray() throws Exception {
        ArduinoPlatformCatalog.parse(Collections.singletonList("{\"notPackages\":[]}"));
    }

    @Test(expected = JSONException.class)
    public void rejectsEmptyPlatformCatalogue() throws Exception {
        ArduinoPlatformCatalog.parse(Collections.singletonList("{\"packages\":[{\"name\":\"empty\",\"platforms\":[]}]}"));
    }
    @Test
    public void listsUniquePublishedBoardNamesAcrossIndexesCaseInsensitively() throws Exception {
        String secondIndex = "{\\"packages\\":[{\\"name\\":\\"vendor\\",\\"platforms\\":["
                + "{\\"name\\":\\"Vendor Boards\\",\\"version\\":\\"2.0.0\\",\\"architecture\\":\\"vendor\\","
                + "\\"boards\\":[{\\"name\\":\\"Custom Board\\"},{\\"name\\":\\"arduino uno\\"}]}]}]}";
        List<String> names = ArduinoPlatformCatalog.publishedBoardNames(
                java.util.Arrays.asList(INDEX, secondIndex));
        assertEquals(2, names.size());
        assertTrue(names.contains("Arduino Uno"));
        assertTrue(names.contains("Custom Board"));
    }

}

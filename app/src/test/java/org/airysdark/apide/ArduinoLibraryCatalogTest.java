package org.airysdark.apide;

import org.json.JSONException;
import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class ArduinoLibraryCatalogTest {
    private static final String INDEX = "{\"libraries\":["
            + "{\"name\":\"Example Library\",\"version\":\"1.2.0\","
            + "\"sentence\":\"An example\",\"architectures\":\"*\","
            + "\"url\":\"https://example.com/example.zip\","
            + "\"checksum\":\"SHA-256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\","
            + "\"size\":123,\"dependencies\":[{\"name\":\"Wire\",\"version\":\"1.0\"}]},"
            + "{\"name\":\"Example Library\",\"version\":\"2.0.0\",\"url\":\"http://bad.example/lib.zip\",\"checksum\":\"bad\",\"size\":-1}"
            + "]}";

    @Test public void parsesVersionsAndDependenciesAndValidatesArchiveMetadata() throws Exception {
        List<ArduinoLibraryCatalog.LibraryVersion> versions = ArduinoLibraryCatalog.parse(Arrays.asList(INDEX));
        assertEquals(2, versions.size());
        assertEquals("Example Library@1.2.0", versions.get(0).key());
        assertEquals(1, versions.get(0).dependencies.size());
        assertEquals("Wire", versions.get(0).dependencies.get(0).name);
        assertTrue(versions.get(0).hasVerifiedArchiveMetadata());
        assertFalse(versions.get(1).hasVerifiedArchiveMetadata());
    }

    @Test public void searchesNameAndSummaryCaseInsensitively() throws Exception {
        List<ArduinoLibraryCatalog.LibraryVersion> versions = ArduinoLibraryCatalog.parse(Arrays.asList(INDEX));
        assertEquals(2, ArduinoLibraryCatalog.findVersions(versions, "EXAMPLE").size());
        assertEquals(2, ArduinoLibraryCatalog.findVersions(versions, "example library").size());
        assertEquals(1, ArduinoLibraryCatalog.findVersions(versions, "an example").size());
        assertTrue(ArduinoLibraryCatalog.findVersions(versions, "missing").isEmpty());
    }

    @Test public void rejectsMissingLibrariesArray() throws Exception {
        try {
            ArduinoLibraryCatalog.parse(Arrays.asList("{\"packages\":[]}"));
            fail("Expected missing libraries array to be rejected");
        } catch (JSONException expected) { assertTrue(expected.getMessage().contains("libraries")); }
    }

    @Test public void rejectsEmptyCatalog() throws Exception {
        try {
            ArduinoLibraryCatalog.parse(Arrays.asList("{\"libraries\":[]}"));
            fail("Expected empty library index to be rejected");
        } catch (JSONException expected) { assertTrue(expected.getMessage().contains("No usable")); }
    }
}

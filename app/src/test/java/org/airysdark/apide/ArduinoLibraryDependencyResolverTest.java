package org.airysdark.apide;

import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class ArduinoLibraryDependencyResolverTest {
    private static final String HASH = "SHA-256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static String library(String name, String version, String dependency) {
        String deps = dependency == null ? "" : ",\"dependencies\":[" + dependency + "]";
        return "{\"libraries\":[{\"name\":\"" + name + "\",\"version\":\"" + version
                + "\",\"url\":\"https://example.com/" + name + "-" + version + ".zip\","
                + "\"checksum\":\"" + HASH + "\",\"size\":100" + deps + "}]}";
    }
    private static String dep(String name, String version) {
        return "{\"name\":\"" + name + "\",\"version\":\"" + version + "\"}";
    }

    @Test public void resolvesExactDependenciesBeforeRequestedLibrary() throws Exception {
        List<ArduinoLibraryCatalog.LibraryVersion> catalogue = ArduinoLibraryCatalog.parse(Arrays.asList(
                library("Wire", "1.0.0", null), library("Wire", "2.0.0", null),
                library("Display", "1.0.0", dep("Wire", "1.0.0"))));
        ArduinoLibraryDependencyResolver.Plan plan =
                ArduinoLibraryDependencyResolver.resolve(catalogue, catalogue.get(2));
        assertEquals(2, plan.installOrder.size());
        assertEquals("Wire@1.0.0", plan.installOrder.get(0).key());
        assertEquals("Display@1.0.0", plan.installOrder.get(1).key());
    }

    @Test public void choosesHighestDottedVersionWhenDependencyVersionIsBlank() throws Exception {
        List<ArduinoLibraryCatalog.LibraryVersion> catalogue = ArduinoLibraryCatalog.parse(Arrays.asList(
                library("Wire", "1.9.0", null), library("Wire", "1.10.0", null),
                library("Display", "1.0.0", dep("Wire", ""))));
        ArduinoLibraryDependencyResolver.Plan plan =
                ArduinoLibraryDependencyResolver.resolve(catalogue, catalogue.get(2));
        assertEquals("Wire@1.10.0", plan.installOrder.get(0).key());
    }

    @Test public void rejectsCircularDependencyGraph() throws Exception {
        List<ArduinoLibraryCatalog.LibraryVersion> catalogue = ArduinoLibraryCatalog.parse(Arrays.asList(
                library("Alpha", "1.0.0", dep("Beta", "1.0.0")),
                library("Beta", "1.0.0", dep("Alpha", "1.0.0"))));
        try {
            ArduinoLibraryDependencyResolver.resolve(catalogue, catalogue.get(0));
            fail("Expected circular dependency to be rejected");
        } catch (ArduinoLibraryDependencyResolver.ResolutionException expected) {
            assertTrue(expected.getMessage().contains("Circular"));
        }
    }

    @Test public void rejectsMissingDependencyAndUnsafeArchiveMetadata() throws Exception {
        List<ArduinoLibraryCatalog.LibraryVersion> missing = ArduinoLibraryCatalog.parse(Arrays.asList(
                library("Display", "1.0.0", dep("Wire", "1.0.0"))));
        try { ArduinoLibraryDependencyResolver.resolve(missing, missing.get(0)); fail("Expected missing dependency"); }
        catch (ArduinoLibraryDependencyResolver.ResolutionException expected) { assertTrue(expected.getMessage().contains("Wire")); }

        List<ArduinoLibraryCatalog.LibraryVersion> unsafe = ArduinoLibraryCatalog.parse(Arrays.asList(
                "{\"libraries\":[{\"name\":\"Bad\",\"version\":\"1.0\",\"url\":\"http://example.com/a.zip\",\"checksum\":\"bad\",\"size\":-1}]}"));
        try { ArduinoLibraryDependencyResolver.resolve(unsafe, unsafe.get(0)); fail("Expected unsafe archive rejection"); }
        catch (ArduinoLibraryDependencyResolver.ResolutionException expected) { assertTrue(expected.getMessage().contains("metadata")); }
    }
}

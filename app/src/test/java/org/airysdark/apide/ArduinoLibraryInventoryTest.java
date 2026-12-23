package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.nio.file.Files;
import java.util.List;
import static org.junit.Assert.*;

public class ArduinoLibraryInventoryTest {
    private static final String HASH = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    @Test public void persistsValidatedEntriesAndEnableState() throws Exception {
        File base = Files.createTempDirectory("apide-library-inventory").toFile();
        File root = new File(base, "libraries");
        File library = new File(root, "Example");
        assertTrue(library.mkdirs());
        File src = new File(library, "src");
        assertTrue(src.mkdirs());
        File source = new File(src, "Example.cpp");
        assertTrue(source.createNewFile());
        CustomArduinoLibraryValidator.Report report = CustomArduinoLibraryValidator.validate(library);
        File registry = new File(base, "inventory.properties");
        ArduinoLibraryInventory inventory = new ArduinoLibraryInventory(root, registry);
        inventory.registerValidated("Example", "1.2.3", library, HASH, report);

        List<ArduinoLibraryInventory.Entry> entries =
                new ArduinoLibraryInventory(root, registry).list();
        assertEquals(1, entries.size());
        assertEquals("Example@1.2.3", entries.get(0).key());
        assertTrue(entries.get(0).enabled);
        assertEquals(HASH, entries.get(0).sha256);

        inventory.setEnabled("Example", "1.2.3", false);
        assertFalse(new ArduinoLibraryInventory(root, registry).list().get(0).enabled);
        inventory.forget("Example", "1.2.3");
        assertTrue(new ArduinoLibraryInventory(root, registry).list().isEmpty());
        assertTrue("forgetting inventory must not delete package files", source.isFile());
    }

    @Test public void rejectsDirectoriesOutsideLibraryRoot() throws Exception {
        File base = Files.createTempDirectory("apide-library-outside").toFile();
        File root = new File(base, "libraries");
        File outside = new File(base, "outside");
        assertTrue(outside.mkdirs());
        File src = new File(outside, "src");
        assertTrue(src.mkdirs());
        File source = new File(src, "Example.cpp");
        assertTrue(source.createNewFile());
        CustomArduinoLibraryValidator.Report report = CustomArduinoLibraryValidator.validate(outside);
        ArduinoLibraryInventory inventory = new ArduinoLibraryInventory(root, new File(base, "inventory.properties"));
        try {
            inventory.registerValidated("Example", "1.0.0", outside, HASH, report);
            fail("Expected outside-root rejection");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("private library root")
                    || expected.getMessage().contains("outside"));
        }
    }

    @Test public void rejectsMalformedInventoryFormat() throws Exception {
        File base = Files.createTempDirectory("apide-library-bad-inventory").toFile();
        File root = new File(base, "libraries");
        assertTrue(root.mkdirs());
        File registry = new File(base, "inventory.properties");
        Files.write(registry.toPath(), "formatVersion=99\ncount=0\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        try {
            new ArduinoLibraryInventory(root, registry).list();
            fail("Expected format rejection");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("Unsupported"));
        }
    }
}

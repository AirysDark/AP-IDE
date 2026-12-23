package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import static org.junit.Assert.*;

public class ArduinoProjectSettingsTest {
    @Test public void persistsExactBoardCoreAndLibraryPins() throws Exception {
        File dir = freshDirectory();
        try {
            ArduinoProjectSettings settings = new ArduinoProjectSettings();
            settings.setBoardId("arduino:avr:uno");
            settings.setCorePin("arduino:avr", "1.8.6");
            settings.requireLibrary("Wire", "1.0.2");
            settings.requireLibrary("Some Library", "2.4.0");
            settings.save(dir);
            ArduinoProjectSettings loaded = ArduinoProjectSettings.load(dir);
            assertEquals("arduino:avr:uno", loaded.getBoardId());
            assertEquals("arduino:avr", loaded.getCorePackageId());
            assertEquals("1.8.6", loaded.getCoreVersion());
            assertEquals("1.0.2", loaded.getRequiredLibraries().get("Wire"));
            assertEquals("2.4.0", loaded.getRequiredLibraries().get("Some Library"));
        } finally { deleteTree(dir); }
    }

    @Test public void newProjectLoadsEmptySettings() throws Exception {
        File dir = freshDirectory();
        try {
            ArduinoProjectSettings loaded = ArduinoProjectSettings.load(dir);
            assertEquals("", loaded.getBoardId());
            assertTrue(loaded.getRequiredLibraries().isEmpty());
        } finally { deleteTree(dir); }
    }

    @Test public void refusesHalfSpecifiedCorePin() throws Exception {
        ArduinoProjectSettings settings = new ArduinoProjectSettings();
        try {
            settings.setCorePin("arduino:avr", "");
            fail("Expected incomplete core pin to be rejected");
        } catch (IOException expected) { assertTrue(expected.getMessage().contains("both")); }
    }

    @Test public void reportsExactOfflineRequirementsMissing() throws Exception {
        ArduinoProjectSettings settings = new ArduinoProjectSettings();
        settings.setCorePin("arduino:avr", "1.8.6");
        settings.requireLibrary("Wire", "1.0.2");
        Map<String, String> missing = settings.missingOfflineRequirements(
                Collections.singleton("arduino:avr@1.8.6"),
                Collections.singletonMap("Wire", "1.0.1"));
        assertEquals(1, missing.size());
        assertEquals("Wire@1.0.2", missing.get("library:Wire"));
    }

    @Test public void rejectsUnsupportedSettingsFormat() throws Exception {
        File dir = freshDirectory();
        try {
            File file = new File(dir, ArduinoProjectSettings.FILE_NAME);
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write("formatVersion=99\n".getBytes(StandardCharsets.UTF_8));
            }
            try {
                ArduinoProjectSettings.load(dir);
                fail("Expected unknown format to be rejected");
            } catch (IOException expected) { assertTrue(expected.getMessage().contains("Unsupported")); }
        } finally { deleteTree(dir); }
    }

    private File freshDirectory() throws IOException {
        File dir = File.createTempFile("apide-project-settings-", ".tmp");
        if (!dir.delete() || !dir.mkdir()) throw new IOException("Cannot create test directory.");
        return dir;
    }

    private void deleteTree(File file) throws IOException {
        if (Files.isSymbolicLink(file.toPath())) { Files.deleteIfExists(file.toPath()); return; }
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        Files.deleteIfExists(file.toPath());
    }
}

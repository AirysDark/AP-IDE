package org.airysdark.apide;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

public class ArduinoHardwareBundleInstallerTest {
    private static byte[] zip(String path, String body) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(path));
            zip.write(body.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    @Test public void installsBundlePrivatelyAndIsIdempotent() throws Exception {
        File parent = Files.createTempDirectory("apide-hardware-bundle").toFile();
        byte[] archive = zip("ArduinoHardware/arduino/boards.txt", "uno.name=Arduino Uno");
        ArduinoHardwareBundleInstaller.Result first = ArduinoHardwareBundleInstaller.install(
                new ByteArrayInputStream(archive), parent);
        assertFalse(first.alreadyInstalled);
        assertEquals(1, first.files);
        assertEquals("uno.name=Arduino Uno", new String(Files.readAllBytes(
                new File(first.directory, "ArduinoHardware/arduino/boards.txt").toPath()), StandardCharsets.UTF_8));

        ArduinoHardwareBundleInstaller.Result second = ArduinoHardwareBundleInstaller.install(
                new ByteArrayInputStream(archive), parent);
        assertTrue(second.alreadyInstalled);
        assertEquals(first.directory.getCanonicalPath(), second.directory.getCanonicalPath());
    }

    @Test public void installsNestedArduinoToolsDirectory() throws Exception {
        File parent = Files.createTempDirectory("apide-hardware-tools").toFile();
        byte[] archive = zip("ArduinoHardware/ArduinoHardware/tools/avr/bin/avr-gcc", "android-tool-fixture");
        ArduinoHardwareBundleInstaller.Result result = ArduinoHardwareBundleInstaller.install(
                new ByteArrayInputStream(archive), parent);
        File tool = new File(result.directory,
                "ArduinoHardware/ArduinoHardware/tools/avr/bin/avr-gcc");
        assertTrue(tool.isFile());
        assertEquals("android-tool-fixture", new String(Files.readAllBytes(tool.toPath()), StandardCharsets.UTF_8));
    }

    @Test public void rejectsTraversalAndDoesNotCreateOutsideFile() throws Exception {
        File parent = Files.createTempDirectory("apide-hardware-traversal").toFile();
        byte[] archive = zip("../escaped.txt", "unsafe");
        try {
            ArduinoHardwareBundleInstaller.install(new ByteArrayInputStream(archive), parent);
            fail("path traversal should be rejected");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("unsafe path") || expected.getMessage().contains("traversal"));
        }
        assertFalse(new File(parent.getParentFile(), "escaped.txt").exists());
        assertFalse(new File(parent, "hardware-source").exists());
    }

    @Test public void refusesToOverwriteIncompleteDestination() throws Exception {
        File parent = Files.createTempDirectory("apide-hardware-existing").toFile();
        File destination = new File(parent, "hardware-source");
        assertTrue(destination.mkdir());
        Files.write(new File(destination, "keep.txt").toPath(), "keep".getBytes(StandardCharsets.UTF_8));
        try {
            ArduinoHardwareBundleInstaller.install(
                    new ByteArrayInputStream(zip("x.txt", "x")), parent);
            fail("incomplete destination should be preserved and rejected");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("preserved"));
        }
        assertTrue(new File(destination, "keep.txt").isFile());
    }
}

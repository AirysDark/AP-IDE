package org.airysdark.apide;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class SketchFileNamingTest {
    @Test public void defaultsToIno() {
        assertEquals("sketch.ino", SketchFileNaming.normalize("", "sketch.ino"));
        assertEquals("Blink.ino", SketchFileNaming.normalize("Blink", "sketch.ino"));
    }

    @Test public void removesAccidentalTxtExtension() {
        assertEquals("Untitled.ino", SketchFileNaming.normalize("Untitled.ino.txt", "sketch.ino"));
    }

    @Test public void preservesOnlySupportedSourceExtensions() {
        assertEquals("pins.h", SketchFileNaming.normalize("pins.h", "sketch.ino"));
        assertEquals("display.cpp", SketchFileNaming.normalize("display.cpp", "sketch.ino"));
        assertEquals("notes.ino", SketchFileNaming.normalize("notes.txt", "sketch.ino"));
        assertEquals("code.ino", SketchFileNaming.normalize("code.c", "sketch.ino"));
    }

    @Test public void sanitizesPathSeparators() {
        assertEquals("folder_name.ino", SketchFileNaming.normalize("folder/name.txt", "sketch.ino"));
    }
}

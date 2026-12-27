package org.airysdark.apide;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class SketchProjectAnalyzerTest {
    private SketchProjectAnalyzer.SourceFile file(String name, String source) {
        return new SketchProjectAnalyzer.SourceFile(name, source);
    }

    @Test public void combinesAllInoTabsForRequiredFunctions() {
        SketchProjectAnalyzer.Result result = SketchProjectAnalyzer.analyze(Arrays.asList(
                file("Main.ino", "void setup() {}"),
                file("Extra.ino", "void loop() {}"),
                file("Pins.h", "#pragma once")));
        assertTrue(result.passed);
        assertTrue(result.message.contains("2 .ino tab(s)"));
        assertTrue(result.message.contains("1 companion source file(s)"));
    }

    @Test public void requiresAtLeastOneInoFile() {
        SketchProjectAnalyzer.Result result = SketchProjectAnalyzer.analyze(
                Collections.singletonList(file("Pins.h", "#pragma once")));
        assertFalse(result.passed);
        assertTrue(result.message.contains("no .ino sketch tab"));
    }

    @Test public void rejectsDuplicateNamesIgnoringCase() {
        SketchProjectAnalyzer.Result result = SketchProjectAnalyzer.analyze(Arrays.asList(
                file("Main.ino", "void setup() {} void loop() {}"),
                file("main.INO", "void setup() {} void loop() {}")));
        assertFalse(result.passed);
        assertTrue(result.message.contains("duplicate tab filename"));
    }

    @Test public void checksCombinedInoContents() {
        SketchProjectAnalyzer.Result result = SketchProjectAnalyzer.analyze(Arrays.asList(
                file("Main.ino", "void setup() {}"),
                file("Extra.ino", "int value = 3;")));
        assertFalse(result.passed);
        assertTrue(result.message.contains("missing void loop()"));
    }

    @Test public void rejectsUnknownExtensions() {
        SketchProjectAnalyzer.Result result = SketchProjectAnalyzer.analyze(
                Collections.singletonList(file("Main.txt", "void setup() {} void loop() {}")));
        assertFalse(result.passed);
        assertTrue(result.message.contains("unsupported source tab extension"));
    }
}
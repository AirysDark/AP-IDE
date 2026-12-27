package org.airysdark.apide;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ArduinoSketchPreprocessorTest {
    @Test public void joinsTabsInCallerProvidedOrderAndAddsArduinoHeader() {
        ArduinoSketchPreprocessor.Result result = ArduinoSketchPreprocessor.preprocess(Arrays.asList(
                new ArduinoSketchPreprocessor.SourceTab("Main.ino", "\uFEFFvoid setup() {}\r\n"),
                new ArduinoSketchPreprocessor.SourceTab("Helpers.ino", "void helper() {}\n")));

        assertTrue(result.generatedSource.startsWith("#include <Arduino.h>\n"));
        assertTrue(result.generatedSource.indexOf("AP-IDE source tab: Main.ino")
                < result.generatedSource.indexOf("AP-IDE source tab: Helpers.ino"));
        assertTrue(result.generatedSource.contains("void setup() {}\n"));
        assertTrue(result.generatedSource.contains("void helper() {}\n"));
        assertEquals(Arrays.asList("Main.ino", "Helpers.ino"), result.sourceFiles);
    }

    @Test public void preservesExistingArduinoHeaderInclude() {
        ArduinoSketchPreprocessor.Result result = ArduinoSketchPreprocessor.preprocess(Arrays.asList(
                new ArduinoSketchPreprocessor.SourceTab("Main.ino",
                        "#include <Arduino.h>\nvoid setup() {}")));
        assertEquals(1, count(result.generatedSource, "#include <Arduino.h>"));
    }

    @Test public void ignoresCommentedOutArduinoIncludes() {
        ArduinoSketchPreprocessor.Result lineComment = ArduinoSketchPreprocessor.preprocess(Arrays.asList(
                new ArduinoSketchPreprocessor.SourceTab("Main.ino",
                        "// #include <Arduino.h>\nvoid setup() {}")));
        assertTrue(lineComment.generatedSource.startsWith("#include <Arduino.h>\n"));

        ArduinoSketchPreprocessor.Result blockComment = ArduinoSketchPreprocessor.preprocess(Arrays.asList(
                new ArduinoSketchPreprocessor.SourceTab("Main.ino",
                        "/*\n#include <Arduino.h>\n*/\nvoid setup() {}")));
        assertTrue(blockComment.generatedSource.startsWith("#include <Arduino.h>\n"));
    }

    @Test public void recognizesIncludeWithTrailingComment() {
        ArduinoSketchPreprocessor.Result result = ArduinoSketchPreprocessor.preprocess(Arrays.asList(
                new ArduinoSketchPreprocessor.SourceTab("Main.ino",
                        "#include <Arduino.h> // core declarations\nvoid setup() {}")));
        assertEquals(1, count(result.generatedSource, "#include <Arduino.h>"));
    }

    @Test public void rejectsDuplicateFilenamesIgnoringCase() {
        assertInvalid(Arrays.asList(
                new ArduinoSketchPreprocessor.SourceTab("Main.ino", ""),
                new ArduinoSketchPreprocessor.SourceTab("main.INO", "")), "Duplicate");
    }

    @Test public void rejectsPathLikeAndNonInoFilenames() {
        assertInvalid(Arrays.asList(new ArduinoSketchPreprocessor.SourceTab("../Main.ino", "")), "Invalid");
        assertInvalid(Arrays.asList(new ArduinoSketchPreprocessor.SourceTab("notes.txt", "")), "Invalid");
    }

    @Test public void rejectsEmptyInputAndNullSource() {
        assertInvalid(java.util.Collections.emptyList(), "At least one");
        assertInvalid(Arrays.asList(new ArduinoSketchPreprocessor.SourceTab("Main.ino", null)), "Source");
    }

    @Test public void resultFileListCannotBeModified() {
        ArduinoSketchPreprocessor.Result result = ArduinoSketchPreprocessor.preprocess(Arrays.asList(
                new ArduinoSketchPreprocessor.SourceTab("Main.ino", "")));
        try {
            result.sourceFiles.add("Other.ino");
            fail("Expected immutable source file list");
        } catch (UnsupportedOperationException expected) {
            assertFalse(result.sourceFiles.contains("Other.ino"));
        }
    }


    @Test public void generatesPrototypesForTopLevelFunctionsOnly() {
        ArduinoSketchPreprocessor.Result result = ArduinoSketchPreprocessor.preprocess(Arrays.asList(
                new ArduinoSketchPreprocessor.SourceTab("Main.ino",
                        "void setup() { helper(2); }\\nint helper(int value) { return value; }\\n"
                        + "void loop() {}\\n")));
        assertTrue(result.generatedSource.contains("int helper(int value);"));
        assertFalse(result.generatedSource.contains("void setup();"));
        assertFalse(result.generatedSource.contains("void loop();"));
    }

    @Test public void ignoresFunctionLikeTextInCommentsAndStrings() {
        ArduinoSketchPreprocessor.Result result = ArduinoSketchPreprocessor.preprocess(Arrays.asList(
                new ArduinoSketchPreprocessor.SourceTab("Main.ino",
                        "// int fake(int x) { return x; }\\n"
                        + "const char* label = \\"int alsoFake() {\\";\\n"
                        + "void setup() {}\\n")));
        assertFalse(result.generatedSource.contains("int fake(int x);"));
        assertFalse(result.generatedSource.contains("int alsoFake();"));
    }

    private static int count(String text, String needle) {
        int found = 0, offset = 0;
        while ((offset = text.indexOf(needle, offset)) >= 0) {
            found++;
            offset += needle.length();
        }
        return found;
    }

    private static void assertInvalid(java.util.List<ArduinoSketchPreprocessor.SourceTab> tabs,
                                      String messagePart) {
        try {
            ArduinoSketchPreprocessor.preprocess(tabs);
            fail("Expected invalid source tabs");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains(messagePart));
        }
    }
}
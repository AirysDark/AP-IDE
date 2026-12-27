package org.airysdark.apide;

import org.junit.Test;
import static org.junit.Assert.*;

public class SketchSourceAnalyzerTest {
    @Test public void acceptsBasicSketch() {
        assertTrue(SketchSourceAnalyzer.analyze("void setup() { }\nvoid loop() { }\n").passed);
    }

    @Test public void ignoresBracesInStringsAndComments() {
        assertTrue(SketchSourceAnalyzer.analyze("void setup(){ const char* s = \"}\"; // {\n}\n/* } */ void loop(){}").passed);
    }

    @Test public void ignoresFakeFunctionsInComments() {
        SketchSourceAnalyzer.Result r = SketchSourceAnalyzer.analyze("// void setup() {}\n/* void loop() {} */");
        assertFalse(r.passed);
        assertTrue(r.message.contains("setup"));
    }

    @Test public void detectsExtraClosingBrace() {
        SketchSourceAnalyzer.Result r = SketchSourceAnalyzer.analyze("void setup() {} } void loop() {}");
        assertFalse(r.passed);
        assertTrue(r.message.contains("extra closing brace"));
    }

    @Test public void rejectsEmptySource() {
        assertFalse(SketchSourceAnalyzer.analyze("  ").passed);
    }

    @Test public void detectsUnterminatedBlockComment() {
        SketchSourceAnalyzer.Result r = SketchSourceAnalyzer.analyze(
                "void setup() {} void loop() {} /* comment never closes");
        assertFalse(r.passed);
        assertTrue(r.message.contains("block comment"));
    }
}

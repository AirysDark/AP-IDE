package org.airysdark.apide;

import org.junit.Test;
import static org.junit.Assert.*;

public class SketchTodoFinderTest {
    @Test public void reportsLineNumbersAndBothMarkerTypes() {
        SketchTodoFinder.Result r = SketchTodoFinder.find(
                "int x = 1;\n// TODO: wire sensor\n/* FIXME later */", 50);
        assertEquals(2, r.totalMatches);
        assertTrue(r.message.contains("Line 2: TODO: wire sensor"));
        assertTrue(r.message.contains("Line 3: FIXME later"));
    }

    @Test public void markerMatchingIsCaseInsensitive() {
        SketchTodoFinder.Result r = SketchTodoFinder.find("// todo: x\n// fixme: y", 50);
        assertEquals(2, r.totalMatches);
    }

    @Test public void reportsActualTruncationCount() {
        StringBuilder source = new StringBuilder();
        for (int i = 0; i < 53; i++) source.append("// TODO item ").append(i).append('\n');
        SketchTodoFinder.Result r = SketchTodoFinder.find(source.toString(), 50);
        assertEquals(53, r.totalMatches);
        assertEquals(50, r.displayedMatches);
        assertTrue(r.message.contains("Showing 50 of 53 matches."));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNonPositiveLimit() {
        SketchTodoFinder.find("// TODO", 0);
    }

    @Test public void reportsNoMarkers() {
        assertEquals("No TODO or FIXME notes found.",
                SketchTodoFinder.find("void loop() {}", 50).message);
    }
}

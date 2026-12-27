package org.airysdark.apide;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class SketchBuildSnapshotTest {
    private SketchBuildSnapshot.Source source(String name, String content) {
        return new SketchBuildSnapshot.Source(name, content);
    }

    @Test public void fingerprintIgnoresTabOpeningOrder() {
        SketchBuildSnapshot.Result first = SketchBuildSnapshot.create(Arrays.asList(
                source("Main.ino", "void setup() {}"), source("Pins.h", "#pragma once")));
        SketchBuildSnapshot.Result second = SketchBuildSnapshot.create(Arrays.asList(
                source("Pins.h", "#pragma once"), source("Main.ino", "void setup() {}")));
        assertTrue(first.valid);
        assertEquals(first.fingerprint, second.fingerprint);
    }

    @Test public void fingerprintChangesWhenSourceChanges() {
        SketchBuildSnapshot.Result first = SketchBuildSnapshot.create(
                Collections.singletonList(source("Main.ino", "void setup() {}")));
        SketchBuildSnapshot.Result second = SketchBuildSnapshot.create(
                Collections.singletonList(source("Main.ino", "void setup() { int x = 1; }")));
        assertNotEquals(first.fingerprint, second.fingerprint);
    }

    @Test public void rejectsDuplicateNamesIgnoringCase() {
        SketchBuildSnapshot.Result result = SketchBuildSnapshot.create(Arrays.asList(
                source("Main.ino", "a"), source("main.INO", "b")));
        assertFalse(result.valid);
        assertTrue(result.message.contains("Duplicate"));
    }

    @Test public void trimsFilenamesBeforeFingerprintingAndDuplicateChecks() {
        SketchBuildSnapshot.Result trimmed = SketchBuildSnapshot.create(
                Collections.singletonList(source(" Main.ino ", "code")));
        SketchBuildSnapshot.Result plain = SketchBuildSnapshot.create(
                Collections.singletonList(source("Main.ino", "code")));
        assertTrue(trimmed.valid);
        assertEquals(plain.fingerprint, trimmed.fingerprint);
        SketchBuildSnapshot.Result duplicate = SketchBuildSnapshot.create(Arrays.asList(
                source("Main.ino", "a"), source(" main.ino ", "b")));
        assertFalse(duplicate.valid);
    }

    @Test public void rejectsPathLikeAndControlCharacterFilenames() {
        assertFalse(SketchBuildSnapshot.create(Collections.singletonList(
                source("../Main.ino", "code"))).valid);
        assertFalse(SketchBuildSnapshot.create(Collections.singletonList(
                source("folder\\\\Main.ino", "code"))).valid);
        assertFalse(SketchBuildSnapshot.create(Collections.singletonList(
                source("Main\\n.ino", "code"))).valid);
    }

    @Test public void rejectsEmptySnapshot() {
        assertFalse(SketchBuildSnapshot.create(Collections.<SketchBuildSnapshot.Source>emptyList()).valid);
    }
}
package org.airysdark.apide;

import org.json.JSONArray;
import org.junit.Test;
import static org.junit.Assert.*;

public class EditorHistoryTest {
    @Test public void undoAndRedoMoveBetweenSnapshots() {
        EditorHistory history = new EditorHistory();
        history.recordBeforeEdit("a");
        history.recordBeforeEdit("ab");
        assertEquals("ab", history.apply(true, "abc"));
        assertEquals("abc", history.apply(false, "ab"));
    }

    @Test public void newEditClearsRedoHistory() {
        EditorHistory history = new EditorHistory();
        history.recordBeforeEdit("a");
        history.recordBeforeEdit("ab");
        history.apply(true, "abc");
        history.recordBeforeEdit("a");
        assertFalse(history.canApply(false));
    }

    @Test public void historyIsBoundedToOneHundredSnapshots() {
        EditorHistory history = new EditorHistory();
        for (int i = 0; i < 150; i++) history.recordBeforeEdit("source-" + i);
        assertEquals(EditorHistory.MAX_SNAPSHOTS, history.toJsonArray(true).length());
    }

    @Test public void restoresPersistedUndoAndRedoHistory() {
        JSONArray undo = new JSONArray(); undo.put("old");
        EditorHistory undoHistory = new EditorHistory();
        undoHistory.restore(undo, null);
        assertEquals("old", undoHistory.apply(true, "current"));

        JSONArray redo = new JSONArray(); redo.put("newer");
        EditorHistory redoHistory = new EditorHistory();
        redoHistory.restore(null, redo);
        assertEquals("newer", redoHistory.apply(false, "current"));
    }

    @Test public void ignoresMissingPersistedHistory() {
        EditorHistory history = new EditorHistory();
        history.restore(null, null);
        assertFalse(history.canApply(true));
        assertFalse(history.canApply(false));
    }
}

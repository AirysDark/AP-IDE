package org.airysdark.apide;

import org.json.JSONArray;

/** Bounded, per-file source history for the sketch editor. */
final class EditorHistory {
    static final int MAX_SNAPSHOTS = 100;
    private final java.util.ArrayList<String> undo = new java.util.ArrayList<>();
    private final java.util.ArrayList<String> redo = new java.util.ArrayList<>();

    void recordBeforeEdit(String source) {
        if (undo.isEmpty() || !undo.get(undo.size() - 1).equals(source)) addBounded(undo, source);
        redo.clear();
    }

    boolean canApply(boolean undoAction) {
        return !(undoAction ? undo : redo).isEmpty();
    }

    String apply(boolean undoAction, String currentSource) {
        java.util.ArrayList<String> from = undoAction ? undo : redo;
        java.util.ArrayList<String> to = undoAction ? redo : undo;
        if (from.isEmpty()) return currentSource;
        addBounded(to, currentSource);
        return from.remove(from.size() - 1);
    }

    JSONArray toJsonArray(boolean undoAction) {
        JSONArray array = new JSONArray();
        for (String snapshot : undoAction ? undo : redo) array.put(snapshot);
        return array;
    }

    void restore(JSONArray savedUndo, JSONArray savedRedo) {
        restoreOne(savedUndo, undo);
        restoreOne(savedRedo, redo);
    }

    private static void restoreOne(JSONArray saved, java.util.ArrayList<String> destination) {
        destination.clear();
        if (saved == null) return;
        int start = Math.max(0, saved.length() - MAX_SNAPSHOTS);
        for (int i = start; i < saved.length(); i++) {
            String snapshot = saved.optString(i, null);
            if (snapshot != null) destination.add(snapshot);
        }
    }

    private static void addBounded(java.util.ArrayList<String> list, String value) {
        list.add(value);
        if (list.size() > MAX_SNAPSHOTS) list.remove(0);
    }
}

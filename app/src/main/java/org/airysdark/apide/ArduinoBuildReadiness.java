package org.airysdark.apide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Pure, testable decision logic for whether AP-IDE can begin a real Arduino build. */
public final class ArduinoBuildReadiness {
    public enum State { NO_SELECTION, CORE_MISSING, CORE_DISABLED, BOARD_NOT_SELECTED, CORE_BOARD_MISMATCH, TOOLCHAIN_MISSING, INVENTORY_ERROR }

    public static final class Report {
        public final State state;
        public final String summary;
        public final List<String> blockers;

        private Report(State state, String summary, List<String> blockers) {
            this.state = state;
            this.summary = summary;
            this.blockers = Collections.unmodifiableList(new ArrayList<>(blockers));
        }

        public boolean canCompile() { return false; }
        public String format() {
            StringBuilder out = new StringBuilder(summary);
            for (String blocker : blockers) out.append("\n• ").append(blocker);
            out.append("\n\nDiagnostic only: this report does not compile code or execute downloaded tools.");
            return out.toString();
        }
    }

    private ArduinoBuildReadiness() { }

    public static Report evaluate(String packageId, String version, String architecture,
            List<ArduinoCoreInventory.Entry> installed, String inventoryError) {
        return evaluateInternal(null, packageId, version, architecture, installed, inventoryError);
    }

    /** Evaluates build readiness against the project board when a board ID is available. */
    public static Report evaluate(String boardId, String packageId, String version, String architecture,
            List<ArduinoCoreInventory.Entry> installed, String inventoryError) {
        return evaluateInternal(boardId == null ? "" : boardId.trim(),
                packageId, version, architecture, installed, inventoryError);
    }

    private static Report evaluateInternal(String boardId, String packageId, String version,
            String architecture, List<ArduinoCoreInventory.Entry> installed, String inventoryError) {
        List<String> blockers = new ArrayList<>();
        if (inventoryError != null && !inventoryError.trim().isEmpty()) {
            blockers.add("Core inventory could not be safely read: " + inventoryError.trim());
            blockers.add("Inspect SDK Manager and the interrupted-install diagnostic.");
            return new Report(State.INVENTORY_ERROR, "Installed core: inventory unavailable", blockers);
        }
        if (blank(packageId) || blank(version) || blank(architecture)) {
            blockers.add("Select a board core version in SDK Manager.");
            return new Report(State.NO_SELECTION, "Selected core: none", blockers);
        }
        ArduinoCoreInventory.Entry matched = null;
        if (installed != null) {
            for (ArduinoCoreInventory.Entry entry : installed) {
                if (entry != null && packageId.equals(entry.packageId)
                        && version.equals(entry.version) && architecture.equals(entry.architecture)) {
                    matched = entry;
                    break;
                }
            }
        }
        if (matched == null) {
            blockers.add("Install the selected platform core before building.");
            return new Report(State.CORE_MISSING, "Installed core: not found", blockers);
        }
        if (!matched.enabled) {
            blockers.add("Enable this core in Installed Core Versions.");
            return new Report(State.CORE_DISABLED, "Installed core: registered/disabled", blockers);
        }
        if (boardId != null) {
            if (boardId.isEmpty()) {
                blockers.add("Select or pin a board ID in the project settings before building.");
                return new Report(State.BOARD_NOT_SELECTED, "Build board: not selected", blockers);
            }
            if (!matched.boardIds.isEmpty() && !supportsBoard(matched.boardIds, boardId)) {
                blockers.add("The selected board is not listed as supported by this installed core version.");
                blockers.add("Select a compatible core or correct the project's pinned board ID.");
                return new Report(State.CORE_BOARD_MISMATCH, "Installed core: board compatibility mismatch", blockers);
            }
            if (matched.boardIds.isEmpty()) {
                blockers.add("This core inventory entry has no stable board IDs; board compatibility cannot be confirmed.");
            }
        }
        blockers.add("Compiler toolchain activation and Arduino build orchestration are not implemented.");
        blockers.add("Compiler compatibility for this Android ABI has not been established.");
        blockers.add("Implement and verify an Android-native compiler/toolchain before enabling builds.");
        return new Report(State.TOOLCHAIN_MISSING, "Installed core: registered/enabled", blockers);
    }

    private static boolean supportsBoard(List<String> boardIds, String boardId) {
        if (boardIds.contains(boardId)) return true;
        int separator = boardId.lastIndexOf(':');
        String shortId = separator >= 0 ? boardId.substring(separator + 1) : boardId;
        return !shortId.isEmpty() && boardIds.contains(shortId);
    }

    private static boolean blank(String value) { return value == null || value.trim().isEmpty(); }
}
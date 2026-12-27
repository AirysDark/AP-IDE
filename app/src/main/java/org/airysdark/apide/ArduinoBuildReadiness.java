package org.airysdark.apide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Pure, testable decision logic for whether AP-IDE can begin a real Arduino build. */
public final class ArduinoBuildReadiness {
    public enum State { NO_SELECTION, CORE_MISSING, CORE_DISABLED, TOOLCHAIN_MISSING, INVENTORY_ERROR }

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
        blockers.add("Compiler toolchain activation and Arduino build orchestration are not implemented.");
        blockers.add("Compiler compatibility for this Android ABI has not been established.");
        blockers.add("Implement and verify an Android-native compiler/toolchain before enabling builds.");
        return new Report(State.TOOLCHAIN_MISSING, "Installed core: registered/enabled", blockers);
    }

    private static boolean blank(String value) { return value == null || value.trim().isEmpty(); }
}
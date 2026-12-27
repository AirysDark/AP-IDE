package org.airysdark.apide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Checks whether saved exact project pins are represented by enabled inventory entries.
 * This is an inventory check only; it does not verify archive contents or compiler compatibility.
 */
public final class ArduinoDependencyReadiness {
    public final boolean satisfied;
    public final List<String> blockers;

    private ArduinoDependencyReadiness(boolean satisfied, List<String> blockers) {
        this.satisfied = satisfied;
        this.blockers = Collections.unmodifiableList(new ArrayList<>(blockers));
    }

    public static ArduinoDependencyReadiness evaluate(ArduinoBuildManifest manifest,
            List<ArduinoCoreInventory.Entry> cores,
            List<ArduinoLibraryInventory.Entry> libraries,
            String coreInventoryError, String libraryInventoryError) {
        List<String> blockers = new ArrayList<>();
        if (manifest == null || !manifest.valid) {
            blockers.add("A valid build manifest is required before checking pinned dependencies.");
            return new ArduinoDependencyReadiness(false, blockers);
        }
        if (coreInventoryError != null && !coreInventoryError.trim().isEmpty()) {
            blockers.add("Core inventory could not be read: " + coreInventoryError.trim());
        } else {
            boolean foundCore = false;
            if (cores != null) {
                for (ArduinoCoreInventory.Entry entry : cores) {
                    if (entry != null && manifest.corePackageId.equals(entry.packageId)
                            && manifest.coreVersion.equals(entry.version)
                            && manifest.coreArchitecture.equals(entry.architecture)) {
                        foundCore = true;
                        if (!entry.enabled) blockers.add("Pinned core is disabled: "
                                + entry.packageId + "@" + entry.version);
                        break;
                    }
                }
            }
            if (!foundCore) blockers.add("Pinned core is not installed in the inventory: "
                    + manifest.corePackageId + "@" + manifest.coreVersion
                    + " (" + manifest.coreArchitecture + ")");
        }
        if (libraryInventoryError != null && !libraryInventoryError.trim().isEmpty()) {
            blockers.add("Library inventory could not be read: " + libraryInventoryError.trim());
        } else {
            List<ArduinoLibraryInventory.Entry> available = libraries == null
                    ? Collections.<ArduinoLibraryInventory.Entry>emptyList() : libraries;
            for (Map.Entry<String, String> required : manifest.libraryVersions.entrySet()) {
                boolean exactEnabled = false;
                boolean exactDisabled = false;
                for (ArduinoLibraryInventory.Entry entry : available) {
                    if (entry != null && required.getKey().equalsIgnoreCase(entry.name)
                            && required.getValue().equals(entry.version)) {
                        if (entry.enabled) exactEnabled = true;
                        else exactDisabled = true;
                    }
                }
                if (!exactEnabled) {
                    blockers.add(exactDisabled
                            ? "Pinned library is installed but disabled: " + required.getKey() + "@" + required.getValue()
                            : "Pinned library version is not installed: " + required.getKey() + "@" + required.getValue());
                }
            }
        }
        return new ArduinoDependencyReadiness(blockers.isEmpty(), blockers);
    }

    public String format() {
        StringBuilder out = new StringBuilder(satisfied
                ? "Pinned dependencies: inventory matches"
                : "Pinned dependencies: blockers found");
        for (String blocker : blockers) out.append("\n• ").append(blocker);
        out.append("\nInventory metadata is not a compiler or a content-integrity recheck.");
        return out.toString();
    }
}

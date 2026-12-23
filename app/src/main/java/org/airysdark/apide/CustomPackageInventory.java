package org.airysdark.apide;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * In-memory inventory/state model for validated AP-IDE packages.
 *
 * This class does not copy files, activate code, persist state, or execute package content.
 * A future installer must make filesystem changes transactionally and persist its own journal.
 */
public final class CustomPackageInventory {
    public enum State {
        VALIDATED,
        ACTIVE,
        DISABLED
    }

    public static final class Entry {
        public final String packageId;
        public final String displayName;
        public final String version;
        public final String packageType;
        public final List<String> targetBoardIds;
        public final File stagedDirectory;
        public final State state;

        private Entry(CustomBoardPackageManifest manifest, File stagedDirectory, State state) {
            this.packageId = manifest.packageId;
            this.displayName = manifest.displayName;
            this.version = manifest.version;
            this.packageType = manifest.packageType;
            List<String> targets = new ArrayList<>();
            for (CustomBoardPackageManifest.Target target : manifest.targets) {
                if (!targets.contains(target.boardId)) targets.add(target.boardId);
            }
            this.targetBoardIds = Collections.unmodifiableList(targets);
            this.stagedDirectory = stagedDirectory;
            this.state = state;
        }

        private Entry withState(State next) {
            Entry copy = new EntryData(packageId, displayName, version, packageType,
                    targetBoardIds, stagedDirectory, next).toEntry();
            return copy;
        }
    }

    // Private value-copy helper keeps Entry immutable without needing a manifest during transitions.
    private static final class EntryData {
        final String packageId, displayName, version, packageType;
        final List<String> targets;
        final File directory;
        final State state;

        EntryData(String packageId, String displayName, String version, String packageType,
                List<String> targets, File directory, State state) {
            this.packageId = packageId;
            this.displayName = displayName;
            this.version = version;
            this.packageType = packageType;
            this.targets = targets;
            this.directory = directory;
            this.state = state;
        }

        Entry toEntry() {
            return new Entry(packageId, displayName, version, packageType, targets, directory, state);
        }
    }

    private Entry(String packageId, String displayName, String version, String packageType,
            List<String> targets, File directory, State state) {
        this.packageId = packageId;
        this.displayName = displayName;
        this.version = version;
        this.packageType = packageType;
        this.targetBoardIds = Collections.unmodifiableList(new ArrayList<>(targets));
        this.stagedDirectory = directory;
        this.state = state;
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    /** Record a package only after download verification, extraction, and layout validation. */
    public synchronized Entry recordValidated(CustomBoardPackageManifest manifest, File stagedDirectory) {
        if (manifest == null || stagedDirectory == null || !stagedDirectory.isDirectory()) {
            throw new IllegalArgumentException("A parsed manifest and existing validated staging directory are required.");
        }
        String key = key(manifest.packageId, manifest.version);
        if (entries.containsKey(key)) {
            throw new IllegalStateException("This package version is already in the inventory.");
        }
        Entry entry = new Entry(manifest, stagedDirectory, State.VALIDATED);
        entries.put(key, entry);
        return entry;
    }

    /**
     * Mark a validated version active in the model. Any other active version of the same package
     * becomes disabled, preserving it for a future rollback. This is a state model only, not a
     * filesystem activation operation.
     */
    public synchronized Entry activate(String packageId, String version) {
        Entry selected = require(packageId, version);
        if (selected.state == State.ACTIVE) return selected;
        Map<String, Entry> replacements = new LinkedHashMap<>();
        for (Map.Entry<String, Entry> item : entries.entrySet()) {
            Entry existing = item.getValue();
            if (existing.packageId.equals(packageId) && existing.state == State.ACTIVE) {
                replacements.put(item.getKey(), existing.withState(State.DISABLED));
            }
        }
        Entry active = selected.withState(State.ACTIVE);
        replacements.put(key(packageId, version), active);
        entries.putAll(replacements);
        return active;
    }

    public synchronized Entry disable(String packageId, String version) {
        Entry selected = require(packageId, version);
        if (selected.state == State.VALIDATED) {
            throw new IllegalStateException("A package version that was never activated cannot be disabled.");
        }
        Entry disabled = selected.withState(State.DISABLED);
        entries.put(key(packageId, version), disabled);
        return disabled;
    }

    /** Remove inventory metadata only; callers must separately safely remove owned files. */
    public synchronized Entry remove(String packageId, String version) {
        Entry selected = require(packageId, version);
        if (selected.state == State.ACTIVE) {
            throw new IllegalStateException("Disable the active package version before removing it.");
        }
        entries.remove(key(packageId, version));
        return selected;
    }

    public synchronized Entry get(String packageId, String version) {
        return entries.get(key(packageId, version));
    }

    public synchronized List<Entry> snapshot() {
        return Collections.unmodifiableList(new ArrayList<>(entries.values()));
    }

    private Entry require(String packageId, String version) {
        if (packageId == null || version == null) {
            throw new IllegalArgumentException("Package ID and version are required.");
        }
        Entry entry = entries.get(key(packageId, version));
        if (entry == null) throw new IllegalArgumentException("Package version is not in the inventory.");
        return entry;
    }

    private static String key(String packageId, String version) {
        if (packageId == null || version == null || packageId.trim().isEmpty() || version.trim().isEmpty()) {
            throw new IllegalArgumentException("Package ID and version are required.");
        }
        return packageId + "@" + version;
    }
}

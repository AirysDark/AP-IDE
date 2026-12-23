package org.airysdark.apide;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;

/**
 * Project-local, version-pinned Arduino build requirements.
 *
 * Stores intent only: it does not install cores/libraries or claim that a toolchain can compile
 * on Android. The file format is deliberately simple so it can be inspected and backed up.
 */
public final class ArduinoProjectSettings {
    public static final String FILE_NAME = ".ap-ide-project.properties";
    private static final String FORMAT_VERSION = "1";
    private static final int MAX_LIBRARIES = 256;
    private static final int MAX_TEXT_LENGTH = 160;

    private String boardId = "";
    private String corePackageId = "";
    private String coreVersion = "";
    private final Map<String, String> requiredLibraries = new TreeMap<>();

    public synchronized String getBoardId() { return boardId; }
    public synchronized String getCorePackageId() { return corePackageId; }
    public synchronized String getCoreVersion() { return coreVersion; }
    public synchronized Map<String, String> getRequiredLibraries() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(requiredLibraries));
    }

    public synchronized void setBoardId(String value) throws IOException {
        boardId = normalizeOptional(value, "board ID");
    }

    /** Pin both the package identity and exact core version, or clear both with empty values. */
    public synchronized void setCorePin(String packageId, String version) throws IOException {
        String packageValue = normalizeOptional(packageId, "core package ID");
        String versionValue = normalizeOptional(version, "core version");
        if (packageValue.isEmpty() != versionValue.isEmpty()) {
            throw new IOException("Core package ID and version must both be set or both be empty.");
        }
        corePackageId = packageValue;
        coreVersion = versionValue;
    }

    public synchronized void requireLibrary(String name, String version) throws IOException {
        String cleanName = normalizeRequired(name, "library name");
        String cleanVersion = normalizeRequired(version, "library version");
        if (!requiredLibraries.containsKey(cleanName) && requiredLibraries.size() >= MAX_LIBRARIES) {
            throw new IOException("Project has reached the library requirement limit.");
        }
        requiredLibraries.put(cleanName, cleanVersion);
    }

    public synchronized void removeLibraryRequirement(String name) {
        if (name != null) requiredLibraries.remove(name.trim());
    }

    /** Returns a new settings object loaded from the project's settings file. */
    public static ArduinoProjectSettings load(File projectDirectory) throws IOException {
        File file = settingsFile(projectDirectory);
        ArduinoProjectSettings settings = new ArduinoProjectSettings();
        if (!file.exists()) return settings;
        if (Files.isSymbolicLink(file.toPath()) || !file.isFile()) {
            throw new IOException("Project settings must be a regular, non-symlink file.");
        }
        if (file.length() > 256 * 1024) throw new IOException("Project settings file is too large.");
        Properties p = new Properties();
        try (FileInputStream in = new FileInputStream(file)) {
            p.load(in);
        } catch (IllegalArgumentException malformed) {
            throw new IOException("Project settings file is malformed.", malformed);
        }
        if (!FORMAT_VERSION.equals(p.getProperty("formatVersion"))) {
            throw new IOException("Unsupported project settings format.");
        }
        settings.setBoardId(p.getProperty("boardId", ""));
        settings.setCorePin(p.getProperty("corePackageId", ""), p.getProperty("coreVersion", ""));
        int count;
        try {
            count = Integer.parseInt(p.getProperty("library.count", "0"));
        } catch (NumberFormatException invalid) {
            throw new IOException("Project library count is invalid.", invalid);
        }
        if (count < 0 || count > MAX_LIBRARIES) throw new IOException("Project library count is outside its allowed range.");
        for (int i = 0; i < count; i++) {
            String name = p.getProperty("library." + i + ".name");
            String version = p.getProperty("library." + i + ".version");
            if (name == null || version == null) throw new IOException("Project library requirement is incomplete.");
            if (settings.requiredLibraries.containsKey(name)) throw new IOException("Duplicate project library requirement.");
            settings.requireLibrary(name, version);
        }
        return settings;
    }

    /** Atomically persist project settings beside the sketch, preserving the previous file on failure. */
    public synchronized void save(File projectDirectory) throws IOException {
        if (projectDirectory == null) throw new IOException("Project directory is required.");
        if (Files.isSymbolicLink(projectDirectory.toPath())) throw new IOException("Project directory must not be a symbolic link.");
        if (!projectDirectory.exists() && !projectDirectory.mkdirs()) throw new IOException("Cannot create project directory.");
        if (!projectDirectory.isDirectory()) throw new IOException("Project path is not a directory.");
        File file = settingsFile(projectDirectory);
        if (Files.isSymbolicLink(file.toPath())) throw new IOException("Project settings file must not be a symbolic link.");
        Properties p = new Properties();
        p.setProperty("formatVersion", FORMAT_VERSION);
        p.setProperty("boardId", boardId);
        p.setProperty("corePackageId", corePackageId);
        p.setProperty("coreVersion", coreVersion);
        p.setProperty("library.count", Integer.toString(requiredLibraries.size()));
        int i = 0;
        for (Map.Entry<String, String> entry : requiredLibraries.entrySet()) {
            p.setProperty("library." + i + ".name", entry.getKey());
            p.setProperty("library." + i + ".version", entry.getValue());
            i++;
        }
        File temp = File.createTempFile("apide-project-", ".tmp", projectDirectory);
        boolean moved = false;
        try {
            try (FileOutputStream out = new FileOutputStream(temp)) {
                p.store(out, "AP-IDE project build requirements");
                out.getFD().sync();
            }
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } finally {
            if (!moved) Files.deleteIfExists(temp.toPath());
        }
    }

    /** Lists exact requirements missing from supplied installed/offline inventories. */
    public synchronized Map<String, String> missingOfflineRequirements(
            Set<String> offlineCorePins, Map<String, String> offlineLibraries) {
        Map<String, String> missing = new LinkedHashMap<>();
        String corePin = corePackageId.isEmpty() ? "" : corePackageId + "@" + coreVersion;
        if (!corePin.isEmpty() && (offlineCorePins == null || !offlineCorePins.contains(corePin))) {
            missing.put("core", corePin);
        }
        for (Map.Entry<String, String> library : requiredLibraries.entrySet()) {
            String available = offlineLibraries == null ? null : offlineLibraries.get(library.getKey());
            if (!library.getValue().equals(available)) {
                missing.put("library:" + library.getKey(), library.getKey() + "@" + library.getValue());
            }
        }
        return Collections.unmodifiableMap(missing);
    }

    private static File settingsFile(File projectDirectory) throws IOException {
        if (projectDirectory == null) throw new IOException("Project directory is required.");
        return new File(projectDirectory, FILE_NAME);
    }

    private static String normalizeOptional(String value, String label) throws IOException {
        if (value == null || value.trim().isEmpty()) return "";
        return normalizeRequired(value, label);
    }

    private static String normalizeRequired(String value, String label) throws IOException {
        if (value == null) throw new IOException(label + " is required.");
        String clean = value.trim();
        if (clean.isEmpty() || clean.length() > MAX_TEXT_LENGTH
                || clean.indexOf('\n') >= 0 || clean.indexOf('\r') >= 0 || clean.indexOf('\0') >= 0) {
            throw new IOException(label + " is invalid.");
        }
        return clean;
    }
}

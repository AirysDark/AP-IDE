package org.airysdark.apide;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;

/**
 * Durable inventory of already validated Arduino libraries.
 * This registry never downloads, extracts, deletes, or executes package content.
 */
public final class ArduinoLibraryInventory {
    private static final String FORMAT_VERSION = "1";
    private final File libraryRoot;
    private final File inventoryFile;

    public static final class Entry {
        public final String name;
        public final String version;
        public final String directory;
        public final String sha256;
        public final boolean enabled;

        private Entry(String name, String version, String directory, String sha256, boolean enabled) {
            this.name = name;
            this.version = version;
            this.directory = directory;
            this.sha256 = sha256;
            this.enabled = enabled;
        }

        public String key() { return name + "@" + version; }
    }

    public ArduinoLibraryInventory(File libraryRoot, File inventoryFile) {
        if (libraryRoot == null || inventoryFile == null) {
            throw new IllegalArgumentException("Library root and inventory file are required.");
        }
        this.libraryRoot = libraryRoot;
        this.inventoryFile = inventoryFile;
    }

    public synchronized List<Entry> list() throws IOException {
        return readEntries(true);
    }

    private List<Entry> readEntries(boolean requireExistingDirectories) throws IOException {
        Properties properties = readProperties();
        List<Entry> entries = new ArrayList<>();
        String countText = properties.getProperty("count", "0");
        int count;
        try { count = Integer.parseInt(countText); }
        catch (NumberFormatException e) { throw new IOException("Library inventory count is invalid.", e); }
        if (count < 0 || count > 10000) throw new IOException("Library inventory count is outside the safety limit.");
        for (int i = 0; i < count; i++) {
            String prefix = "entry." + i + ".";
            String name = decode(required(properties, prefix + "name"));
            String version = decode(required(properties, prefix + "version"));
            String directory = decode(required(properties, prefix + "directory"));
            String sha256 = required(properties, prefix + "sha256");
            String enabledText = required(properties, prefix + "enabled");
            if (!enabledText.equals("true") && !enabledText.equals("false")) {
                throw new IOException("Library inventory contains an invalid enabled flag.");
            }
            validateIdentity(name, version);
            if (!sha256.matches("(?i)[0-9a-f]{64}")) throw new IOException("Library inventory contains an invalid SHA-256.");
            File resolved = resolveInstalledDirectory(directory);
            if (requireExistingDirectories && !resolved.isDirectory()) {
                throw new IOException("An inventoried library directory is missing: " + name + "@" + version);
            }
            entries.add(new Entry(name, version, resolved.getAbsolutePath(),
                    sha256.toLowerCase(java.util.Locale.ROOT), Boolean.parseBoolean(enabledText)));
        }
        return entries;
    }

    /** Register a library only after its archive and extracted layout have been validated by callers. */
    public synchronized void registerValidated(String name, String version, File installedDirectory,
            String archiveSha256, CustomArduinoLibraryValidator.Report validation) throws IOException {
        validateIdentity(name, version);
        if (validation == null || validation.libraryRoot == null) {
            throw new IOException("A successful structural-validation report is required.");
        }
        if (archiveSha256 == null || !archiveSha256.matches("(?i)[0-9a-f]{64}")) {
            throw new IOException("A valid archive SHA-256 is required.");
        }
        File destination = resolveInstalledDirectory(installedDirectory == null ? null : installedDirectory.getPath());
        File validatedRoot = validation.libraryRoot.getCanonicalFile();
        String destinationPath = destination.getCanonicalPath() + File.separator;
        if (!validatedRoot.getPath().equals(destination.getCanonicalPath())
                && !validatedRoot.getPath().startsWith(destinationPath)) {
            throw new IOException("Validated library content is outside the installed library directory.");
        }
        if (!destination.isDirectory()) throw new IOException("Installed library directory does not exist.");
        List<Entry> entries = new ArrayList<>(list());
        for (Entry entry : entries) {
            if (entry.name.equalsIgnoreCase(name) && entry.version.equals(version)) {
                throw new IOException("This library name and version are already inventoried.");
            }
        }
        entries.add(new Entry(name, version, destination.getCanonicalPath(),
                archiveSha256.toLowerCase(java.util.Locale.ROOT), true));
        write(entries);
    }

    public synchronized void setEnabled(String name, String version, boolean enabled) throws IOException {
        List<Entry> entries = new ArrayList<>(list());
        boolean found = false;
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (entry.name.equals(name) && entry.version.equals(version)) {
                entries.set(i, new Entry(entry.name, entry.version, entry.directory, entry.sha256, enabled));
                found = true;
            }
        }
        if (!found) throw new IOException("Library version is not present in the inventory.");
        write(entries);
    }

    /** Removes only the inventory record; filesystem deletion is intentionally a separate operation. */
    public synchronized void forget(String name, String version) throws IOException {
        List<Entry> entries = new ArrayList<>(readEntries(false));
        boolean removed = entries.removeIf(entry -> entry.name.equals(name) && entry.version.equals(version));
        if (!removed) throw new IOException("Library version is not present in the inventory.");
        write(entries);
    }

    private Properties readProperties() throws IOException {
        Properties properties = new Properties();
        if (!inventoryFile.exists()) return properties;
        if (!inventoryFile.isFile() || Files.isSymbolicLink(inventoryFile.toPath())) {
            throw new IOException("Library inventory path is not a regular file.");
        }
        if (inventoryFile.length() > 2L * 1024L * 1024L) throw new IOException("Library inventory exceeds the size limit.");
        try (FileInputStream input = new FileInputStream(inventoryFile)) { properties.load(input); }
        if (!FORMAT_VERSION.equals(properties.getProperty("formatVersion"))) {
            throw new IOException("Unsupported library inventory format.");
        }
        return properties;
    }

    private void write(List<Entry> entries) throws IOException {
        if (entries.size() > 10000) throw new IOException("Library inventory exceeds the entry limit.");
        Properties properties = new Properties();
        properties.setProperty("formatVersion", FORMAT_VERSION);
        properties.setProperty("count", Integer.toString(entries.size()));
        entries.sort(Comparator.comparing(Entry::key, String.CASE_INSENSITIVE_ORDER));
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            String prefix = "entry." + i + ".";
            properties.setProperty(prefix + "name", encode(entry.name));
            properties.setProperty(prefix + "version", encode(entry.version));
            properties.setProperty(prefix + "directory", encode(entry.directory));
            properties.setProperty(prefix + "sha256", entry.sha256);
            properties.setProperty(prefix + "enabled", Boolean.toString(entry.enabled));
        }
        File parent = inventoryFile.getAbsoluteFile().getParentFile();
        if (parent == null || (!parent.exists() && !parent.mkdirs()) || !parent.isDirectory()) {
            throw new IOException("Cannot create library inventory directory.");
        }
        File temporary = new File(parent, inventoryFile.getName() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary, false)) {
            properties.store(output, "AP-IDE Arduino library inventory");
            output.getFD().sync();
        }
        try {
            try {
                Files.move(temporary.toPath(), inventoryFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary.toPath(), inventoryFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException failure) {
            temporary.delete();
            throw new IOException("Cannot finalize library inventory; previous inventory was preserved when replacement failed.", failure);
        }
    }

    private File resolveInstalledDirectory(String path) throws IOException {
        if (path == null || path.trim().isEmpty()) throw new IOException("Installed library directory is required.");
        if (!libraryRoot.exists() && !libraryRoot.mkdirs()) throw new IOException("Cannot create library root.");
        if (Files.isSymbolicLink(libraryRoot.toPath())) throw new IOException("Library root must not be a symbolic link.");
        File root = libraryRoot.getCanonicalFile();
        File candidate = new File(path).getCanonicalFile();
        String prefix = root.getPath() + File.separator;
        if (!candidate.getPath().startsWith(prefix) || candidate.equals(root)) {
            throw new IOException("Library directory must be a child of the private library root.");
        }
        File current = candidate;
        while (current != null && !current.equals(root)) {
            if (Files.isSymbolicLink(current.toPath())) throw new IOException("Library directory path contains a symbolic link.");
            current = current.getParentFile();
        }
        if (current == null) throw new IOException("Library directory is outside the library root.");
        return candidate;
    }

    private static void validateIdentity(String name, String version) throws IOException {
        if (name == null || !name.matches("[A-Za-z0-9 _+.-]{1,120}")
                || version == null || !version.matches("[A-Za-z0-9.+_-]{1,80}")) {
            throw new IOException("Library name or version contains unsupported characters.");
        }
    }

    private static String required(Properties properties, String key) throws IOException {
        String value = properties.getProperty(key);
        if (value == null || value.isEmpty()) throw new IOException("Library inventory is missing " + key + ".");
        return value;
    }

    private static String encode(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static String decode(String value) throws IOException {
        try {
            return new String(Base64.getDecoder().decode(value), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new IOException("Library inventory contains invalid encoded text.", e);
        }
    }
}

package org.airysdark.apide;

import org.json.JSONException;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Installs one library version from the official Arduino index using verified downloads,
 * isolated extraction, structural validation, versioned destinations, and a durable inventory.
 *
 * This does not execute library code or compile sketches.
 */
public final class ArduinoLibraryInstallPipeline {
    public static final class Result {
        public final String name;
        public final String version;
        public final File installedDirectory;
        public final String sha256;
        private Result(String name, String version, File installedDirectory, String sha256) {
            this.name = name;
            this.version = version;
            this.installedDirectory = installedDirectory;
            this.sha256 = sha256;
        }
    }

    private ArduinoLibraryInstallPipeline() { }

    public static Result install(ArduinoLibraryCatalog.LibraryVersion candidate,
            File privateStagingRoot, File libraryRoot, File inventoryFile) throws IOException {
        if (candidate == null) throw new IllegalArgumentException("A library version is required.");
        ArduinoArtifactMetadata metadata = ArduinoArtifactMetadata.parse(
                candidate.url, candidate.checksum, candidate.sizeBytes);
        if (metadata == null) throw new IOException("Library archive metadata failed HTTPS, size, or SHA-256 validation.");
        if (candidate.sizeBytes > CustomPackageArchiveInspector.MAX_ARCHIVE_BYTES) {
            throw new IOException("Library archive exceeds the safe ZIP inspector limit of 100 MiB.");
        }
        String artifactId = safeToken(candidate.name + "-" + candidate.version).toLowerCase(java.util.Locale.ROOT);
        File archive = ArduinoArtifactDownloader.download(privateStagingRoot, artifactId, metadata);
        CustomBoardPackageManifest.Artifact artifact;
        try {
            artifact = CustomBoardPackageManifest.Artifact.forArduinoLibrary(
                    artifactId, candidate.url, candidate.checksum.replaceFirst("(?i)^SHA-256:", ""),
                    candidate.sizeBytes);
        } catch (JSONException invalid) {
            throw new IOException("Library archive metadata is invalid.", invalid);
        }
        return installVerifiedArchive(candidate.name, candidate.version, archive, artifact,
                privateStagingRoot, libraryRoot, inventoryFile);
    }

    /** Installs a previously verified archive; useful for offline-cache installs and deterministic tests. */
    public static Result installVerifiedArchive(String name, String version, File archive,
            CustomBoardPackageManifest.Artifact artifact, File privateStagingRoot,
            File libraryRoot, File inventoryFile) throws IOException {
        validateIdentity(name, version);
        if (archive == null || artifact == null || privateStagingRoot == null
                || libraryRoot == null || inventoryFile == null) {
            throw new IllegalArgumentException("Archive, artifact, staging, library root, and inventory are required.");
        }
        if (!"arduino-library-archive".equals(artifact.kind)) {
            throw new IOException("Artifact is not an Arduino library archive.");
        }
        File root = ensureSafeRoot(libraryRoot);
        File versionParent = new File(root, safeToken(name));
        if (!versionParent.exists() && !versionParent.mkdirs()) throw new IOException("Cannot create library name directory.");
        if (Files.isSymbolicLink(versionParent.toPath()) || !versionParent.getCanonicalFile().getParentFile().equals(root.getCanonicalFile())) {
            throw new IOException("Library name directory is unsafe.");
        }
        File destination = new File(versionParent, safeToken(version));
        if (destination.exists()) throw new IOException("This library version is already installed; remove or update it explicitly.");
        CustomPackageArchiveExtractor.ValidatedLibrary extracted =
                CustomPackageArchiveExtractor.extractAndValidateLibrary(archive, artifact, privateStagingRoot);
        File extractedRoot = extracted.layout.libraryRoot.getCanonicalFile();
        File extractionParent = extracted.directory.getCanonicalFile();
        String extractionPrefix = extractionParent.getPath() + File.separator;
        if (!extractedRoot.equals(extractionParent)
                && !extractedRoot.getPath().startsWith(extractionPrefix)) {
            deleteTree(extracted.directory);
            throw new IOException("Validated library root is outside its extraction staging directory.");
        }

        boolean moved = false;
        try {
            moveDirectory(extractedRoot, destination);
            moved = true;
            CustomArduinoLibraryValidator.Report installedReport = CustomArduinoLibraryValidator.validate(destination);
            ArduinoLibraryInventory inventory = new ArduinoLibraryInventory(root, inventoryFile);
            inventory.registerValidated(name, version, destination, artifact.sha256, installedReport);
            return new Result(name, version, destination, artifact.sha256);
        } catch (IOException | RuntimeException failure) {
            if (moved) deleteTree(destination);
            throw failure;
        } finally {
            deleteTree(extracted.directory);
        }
    }

    /**
     * Installs a dependency-first catalogue plan as a guarded operation. Existing exact versions
     * are reused. If any new package fails, packages installed by this call are removed in reverse
     * order; rollback failures are attached to the original failure for diagnosis.
     */
    public static List<Result> installPlan(ArduinoLibraryDependencyResolver.Plan plan,
            File privateStagingRoot, File libraryRoot, File inventoryFile) throws IOException {
        if (plan == null || plan.installOrder == null || plan.installOrder.isEmpty()) {
            throw new IOException("A non-empty resolved library installation plan is required.");
        }
        List<Result> installedThisRun = new java.util.ArrayList<>();
        try {
            for (ArduinoLibraryCatalog.LibraryVersion candidate : plan.installOrder) {
                if (candidate == null || !candidate.hasVerifiedArchiveMetadata()) {
                    throw new IOException("The dependency plan contains invalid archive metadata.");
                }
                if (candidate.sizeBytes > CustomPackageArchiveInspector.MAX_ARCHIVE_BYTES) {
                    throw new IOException("Library archive exceeds the safe ZIP inspector limit: " + candidate.key());
                }
                boolean alreadyInstalled = false;
                for (ArduinoLibraryInventory.Entry entry : listInstalled(libraryRoot, inventoryFile)) {
                    if (entry.name.equals(candidate.name) && entry.version.equals(candidate.version)) {
                        alreadyInstalled = true;
                        break;
                    }
                }
                if (alreadyInstalled) continue;
                installedThisRun.add(install(candidate, privateStagingRoot, libraryRoot, inventoryFile));
            }
            return java.util.Collections.unmodifiableList(new java.util.ArrayList<>(installedThisRun));
        } catch (IOException failure) {
            for (int i = installedThisRun.size() - 1; i >= 0; i--) {
                Result installed = installedThisRun.get(i);
                try {
                    remove(libraryRoot, inventoryFile, installed.name, installed.version);
                } catch (IOException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
            throw failure;
        }
    }

    public static List<ArduinoLibraryInventory.Entry> listInstalled(File libraryRoot, File inventoryFile)
            throws IOException {
        return new ArduinoLibraryInventory(libraryRoot, inventoryFile).list();
    }

    /** Removes the inventory record and package directory together, restoring the record if deletion fails. */
    public static void remove(File libraryRoot, File inventoryFile, String name, String version)
            throws IOException {
        validateIdentity(name, version);
        ArduinoLibraryInventory inventory = new ArduinoLibraryInventory(libraryRoot, inventoryFile);
        ArduinoLibraryInventory.Entry selected = null;
        for (ArduinoLibraryInventory.Entry entry : inventory.list()) {
            if (entry.name.equals(name) && entry.version.equals(version)) { selected = entry; break; }
        }
        if (selected == null) throw new IOException("Library version is not installed.");
        File root = ensureSafeRoot(libraryRoot);
        File target = new File(selected.directory).getCanonicalFile();
        String prefix = root.getCanonicalPath() + File.separator;
        if (!target.getPath().startsWith(prefix) || Files.isSymbolicLink(target.toPath())) {
            throw new IOException("Refusing to remove a library outside the private library root.");
        }
        File tombstone = new File(target.getParentFile(), target.getName() + ".removing");
        if (tombstone.exists()) throw new IOException("A removal recovery directory already exists.");
        moveDirectory(target, tombstone);
        try {
            inventory.forget(name, version);
        } catch (IOException failure) {
            moveDirectory(tombstone, target);
            throw failure;
        }
        deleteTree(tombstone);
        File parent = target.getParentFile();
        if (parent != null && parent.isDirectory()) {
            File[] remaining = parent.listFiles();
            if (remaining != null && remaining.length == 0) parent.delete();
        }
    }

    private static File ensureSafeRoot(File root) throws IOException {
        if (!root.exists() && !root.mkdirs()) throw new IOException("Cannot create private library root.");
        if (!root.isDirectory() || Files.isSymbolicLink(root.toPath())) throw new IOException("Library root is not a safe directory.");
        return root.getCanonicalFile();
    }

    private static void moveDirectory(File source, File destination) throws IOException {
        if (destination.exists()) throw new IOException("Destination already exists.");
        try {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(source.toPath(), destination.toPath());
        }
    }

    private static String safeToken(String value) throws IOException {
        if (value == null || value.trim().isEmpty() || value.length() > 120
                || !value.matches("[A-Za-z0-9 _+.-]+") || value.equals(".") || value.equals("..")) {
            throw new IOException("Library name or version contains unsupported path characters.");
        }
        return value.replaceAll("[ .]+", "_");
    }

    private static void validateIdentity(String name, String version) throws IOException {
        safeToken(name);
        safeToken(version);
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}

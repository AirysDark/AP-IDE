package org.airysdark.apide;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collections;

/**
 * Installs the already-prepared platform directory into app-managed core storage and records it
 * in the durable inventory. Tool archives are intentionally not registered as cores.
 *
 * This does not make compiler executables runnable on Android and does not activate toolchains.
 */
public final class ArduinoCoreInstallPipeline {
    public static final class Result {
        public final String packageId;
        public final String version;
        public final File installedDirectory;

        private Result(String packageId, String version, File installedDirectory) {
            this.packageId = packageId;
            this.version = version;
            this.installedDirectory = installedDirectory;
        }
    }

    private ArduinoCoreInstallPipeline() { }

    public static Result install(ArduinoPlatformCatalog.PlatformVersion platform,
            ArduinoArtifactBatchStager.Result staged,
            ArduinoCorePreparationPipeline.Result prepared,
            CustomPackageInstallJournal journal,
            ArduinoCoreInventory inventory, File coreRoot) throws IOException {
        if (platform == null || staged == null || prepared == null || journal == null
                || inventory == null || coreRoot == null) {
            throw new IllegalArgumentException("Platform, staged/prepared batches, journal, inventory and core root are required.");
        }

        CustomPackageInstallJournal.Transaction tx = journal.read();
        if (tx == null || tx.stage != CustomPackageInstallJournal.Stage.EXTRACTED) {
            throw new IOException("A prepared EXTRACTED transaction is required before installation.");
        }
        if (!tx.packageId.equals(platform.packageId) || !tx.version.equals(platform.version)) {
            throw new IOException("Selected platform does not match the durable transaction identity.");
        }
        if (platform.architecture == null || !platform.architecture.matches("[A-Za-z0-9._-]{1,80}")) {
            throw new IOException("Platform architecture is missing or invalid.");
        }
        if (staged.artifacts.isEmpty() || prepared.validatedArchives.artifacts.size() != staged.artifacts.size()
                || prepared.extractedArchives.extractedDirectories.size() != staged.artifacts.size()
                || prepared.packageReports.packages.size() != staged.artifacts.size()) {
            throw new IOException("Staged, validated, extracted and inspected package batches do not match.");
        }

        ArduinoExtractedPackageValidator.PackageReport platformReport = null;
        ArduinoArtifactBatchStager.StagedArtifact platformArtifact = null;
        for (int i = 0; i < staged.artifacts.size(); i++) {
            ArduinoArtifactBatchStager.StagedArtifact candidate = staged.artifacts.get(i);
            ArduinoArtifactBatchValidator.ValidatedArtifact validated = prepared.validatedArchives.artifacts.get(i);
            ArduinoExtractedPackageValidator.PackageReport report = prepared.packageReports.packages.get(i);
            if (candidate == null || validated == null || report == null
                    || !candidate.artifactId.equals(validated.artifactId)
                    || !candidate.artifactId.equals(report.artifactId)) {
                throw new IOException("Prepared package identity mismatch.");
            }
            if (candidate.artifactId.startsWith("platform-")) {
                if (platformArtifact != null) throw new IOException("Multiple platform archives were supplied.");
                platformArtifact = candidate;
                platformReport = report;
            }
        }
        if (platformArtifact == null || platformReport == null || platformReport.platformMetadata == null) {
            throw new IOException("A structurally validated platform archive is required.");
        }
        if (platformArtifact.expectedSha256 == null
                || !platformArtifact.expectedSha256.matches("(?i)[0-9a-f]{64}")
                || !platformArtifact.expectedSha256.equalsIgnoreCase(
                        ArduinoArtifactDownloader.hashFile(platformArtifact.file))) {
            throw new IOException("Platform archive SHA-256 is missing or no longer matches.");
        }

        File stagingRoot = new File(tx.stagingPath).getCanonicalFile();
        File destination = new File(tx.destinationPath).getAbsoluteFile().toPath().normalize().toFile();
        File root = coreRoot.getAbsoluteFile().toPath().normalize().toFile();
        rejectSymlinkPathComponents(root.toPath());
        if (!root.exists() && !root.mkdirs()) throw new IOException("Cannot create private core storage.");
        rejectSymlinkPathComponents(root.toPath());
        File canonicalRoot = root.getCanonicalFile();
        File canonicalDestination = destination.getCanonicalFile();
        if (canonicalDestination.equals(canonicalRoot)
                || !canonicalDestination.getPath().startsWith(canonicalRoot.getPath() + File.separator)) {
            throw new IOException("Install destination must be inside private core storage.");
        }
        if (!canonicalDestination.equals(new File(tx.destinationPath).getCanonicalFile())) {
            throw new IOException("Install destination changed during validation.");
        }
        if (Files.isSymbolicLink(destination.toPath()) || destination.exists()) {
            throw new IOException("Install destination already exists or is a symbolic link.");
        }
        File source = platformReport.platformMetadata.getParentFile().getCanonicalFile();
        boolean sourceIsInStaging = source.getPath().startsWith(stagingRoot.getPath() + File.separator);
        boolean hasPlatformMetadata = new File(source, "platform.txt").isFile()
                && !Files.isSymbolicLink(new File(source, "platform.txt").toPath());
        if (!sourceIsInStaging || !hasPlatformMetadata || !source.isDirectory()
                || source.equals(canonicalDestination)
                || source.getPath().startsWith(canonicalDestination.getPath() + File.separator)
                || canonicalDestination.getPath().startsWith(source.getPath() + File.separator)) {
            throw new IOException("Validated platform directory is not safe to install.");
        }
        // Ensure the selected platform metadata actually belongs to the report's extracted archive.
        boolean reportContainsSource = false;
        for (ArduinoExtractedPackageValidator.PackageReport report : prepared.packageReports.packages) {
            if (report.artifactId.equals(platformArtifact.artifactId)) {
                File archiveRoot = report.directory.getCanonicalFile();
                reportContainsSource = source.equals(archiveRoot)
                        || source.getPath().startsWith(archiveRoot.getPath() + File.separator);
                break;
            }
        }
        if (!reportContainsSource) throw new IOException("Platform directory does not belong to its validated archive.");

        String inventoryId = platform.packageId + ":" + platform.architecture;
        // Fail before touching files when the exact version is already recorded.
        for (ArduinoCoreInventory.Entry entry : inventory.list()) {
            if (entry.packageId.equals(inventoryId) && entry.version.equals(platform.version)) {
                throw new IOException("This exact core version is already installed.");
            }
        }

        File parent = canonicalDestination.getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) {
            throw new IOException("Cannot create core destination parent.");
        }

        boolean moved = false;
        boolean registered = false;
        try {
            journal.advance(CustomPackageInstallJournal.Stage.ACTIVATION_STARTED);
            try {
                Files.move(source.toPath(), canonicalDestination.toPath(), StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(source.toPath(), canonicalDestination.toPath());
            }
            moved = true;
            // The current package-index schema exposes board display names, not stable board IDs.
            // Leave board IDs empty rather than storing names as misleading IDs.
            inventory.registerValidated(inventoryId, platform.version, platform.architecture,
                    Collections.<String>emptyList(), canonicalDestination, platformArtifact.expectedSha256);
            registered = true;
            journal.advance(CustomPackageInstallJournal.Stage.COMMITTED);
            return new Result(inventoryId, platform.version, canonicalDestination);
        } catch (IOException | RuntimeException failure) {
            // Registration persists atomically, but inspect the inventory defensively if
            // registerValidated threw before returning to this method.
            boolean inventoryEntryPresent = registered;
            if (!inventoryEntryPresent) {
                try {
                    for (ArduinoCoreInventory.Entry entry : inventory.list()) {
                        if (entry.packageId.equals(inventoryId) && entry.version.equals(platform.version)) {
                            inventoryEntryPresent = true;
                            break;
                        }
                    }
                } catch (IOException inventoryReadFailure) {
                    failure.addSuppressed(inventoryReadFailure);
                }
            }
            if (inventoryEntryPresent) {
                try { inventory.forget(inventoryId, platform.version); }
                catch (IOException cleanupFailure) { failure.addSuppressed(cleanupFailure); }
            }
            if (moved) {
                try {
                    if (source.exists()) throw new IOException("Original staging path was recreated; refusing to overwrite it during rollback.");
                    File sourceParent = source.getParentFile();
                    if (sourceParent == null || (!sourceParent.isDirectory() && !sourceParent.mkdirs())) {
                        throw new IOException("Cannot recreate platform staging parent during rollback.");
                    }
                    Files.move(canonicalDestination.toPath(), source.toPath());
                } catch (IOException cleanupFailure) { failure.addSuppressed(cleanupFailure); }
            }
            try {
                CustomPackageInstallJournal.Transaction latest = journal.read();
                if (latest != null && latest.stage != CustomPackageInstallJournal.Stage.COMMITTED
                        && latest.stage != CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED) {
                    journal.advance(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED);
                }
            } catch (IOException | RuntimeException journalFailure) { failure.addSuppressed(journalFailure); }
            throw failure;
        }
    }

    /** Reject symlinked ancestors as well as a symlink at the final storage-root path. */
    private static void rejectSymlinkPathComponents(java.nio.file.Path path) throws IOException {
        java.nio.file.Path absolute = path.toAbsolutePath().normalize();
        java.nio.file.Path cursor = absolute.getRoot();
        if (cursor == null) throw new IOException("Core storage path must be absolute.");
        for (java.nio.file.Path segment : absolute) {
            cursor = cursor.resolve(segment);
            if (Files.exists(cursor, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    && Files.isSymbolicLink(cursor)) {
                throw new IOException("Core storage path contains a symbolic link.");
            }
        }
    }
}

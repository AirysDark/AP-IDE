package org.airysdark.apide;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Read-only structural validation of an extracted Arduino archive batch.
 * It checks bounded regular-file trees and requires the selected platform archive to contain
 * exactly one platform.txt. It does not activate, install, or execute package contents.
 */
public final class ArduinoExtractedPackageValidator {
    private static final int MAX_FILES = CustomPackageArchiveInspector.MAX_ENTRIES;
    private static final long MAX_FILE_BYTES = CustomPackageArchiveInspector.MAX_ENTRY_BYTES;
    private static final long MAX_TOTAL_BYTES = CustomPackageArchiveInspector.MAX_EXPANDED_BYTES;

    public static final class PackageReport {
        public final String artifactId;
        public final File directory;
        public final int fileCount;
        public final long totalBytes;
        public final File platformMetadata;

        private PackageReport(String artifactId, File directory, int fileCount,
                long totalBytes, File platformMetadata) {
            this.artifactId = artifactId;
            this.directory = directory;
            this.fileCount = fileCount;
            this.totalBytes = totalBytes;
            this.platformMetadata = platformMetadata;
        }
    }

    public static final class Result {
        public final List<PackageReport> packages;

        private Result(List<PackageReport> packages) {
            this.packages = Collections.unmodifiableList(new ArrayList<>(packages));
        }
    }

    private ArduinoExtractedPackageValidator() { }

    public static Result validate(ArduinoArtifactBatchStager.Result staged,
            ArduinoCoreArchiveExtractor.Result extracted, CustomPackageInstallJournal journal)
            throws IOException {
        if (staged == null || extracted == null || journal == null) {
            throw new IllegalArgumentException("Staged batch, extracted batch and journal are required.");
        }
        CustomPackageInstallJournal.Transaction tx = journal.read();
        if (tx == null || tx.stage != CustomPackageInstallJournal.Stage.EXTRACTED) {
            throw new IOException("Journal must be EXTRACTED before package-layout validation.");
        }
        File stagingRoot = new File(tx.stagingPath).getCanonicalFile();
        File destinationRoot = new File(tx.destinationPath).getCanonicalFile();
        if (staged.artifacts.isEmpty() || staged.artifacts.size() != extracted.extractedDirectories.size()) {
            throw new IOException("Staged and extracted package counts do not match.");
        }
        List<PackageReport> reports = new ArrayList<>();
        // Only clean directories after their canonical location has been proven to be inside
        // this transaction's isolated staging tree. Never delete paths from an untrusted Result.
        List<File> safeDirectories = new ArrayList<>();
        try {
            int platformCount = 0;
            for (int i = 0; i < staged.artifacts.size(); i++) {
                ArduinoArtifactBatchStager.StagedArtifact artifact = staged.artifacts.get(i);
                File directory = extracted.extractedDirectories.get(i);
                if (artifact == null || artifact.artifactId == null || directory == null) {
                    throw new IOException("Staged or extracted package entry is missing.");
                }
                String safeId = artifact.artifactId.replaceAll("[^A-Za-z0-9._-]", "_");
                File expected = new File(stagingRoot, "extracted/" + safeId + ".extracting").getCanonicalFile();
                File canonicalDirectory = directory.getCanonicalFile();
                String stagingPrefix = stagingRoot.getPath() + File.separator;
                if (!canonicalDirectory.equals(expected)
                        || !canonicalDirectory.getPath().startsWith(stagingPrefix)
                        || canonicalDirectory.equals(destinationRoot)
                        || canonicalDirectory.getPath().startsWith(destinationRoot.getPath() + File.separator)
                        || !canonicalDirectory.isDirectory()
                        || Files.isSymbolicLink(directory.toPath())) {
                    throw new IOException("Extracted package directory is outside its expected isolated staging path.");
                }
                safeDirectories.add(canonicalDirectory);
                Scan scan = scanTree(canonicalDirectory);
                File platformMetadata = null;
                if (artifact.artifactId.startsWith("platform-")) {
                    platformCount++;
                    if (scan.platformMetadata.size() != 1) {
                        throw new IOException("Platform archive must contain exactly one platform.txt file.");
                    }
                    platformMetadata = scan.platformMetadata.get(0);
                    if (platformMetadata.length() == 0) {
                        throw new IOException("Platform metadata file is empty.");
                    }
                }
                reports.add(new PackageReport(artifact.artifactId, canonicalDirectory,
                        scan.fileCount, scan.totalBytes, platformMetadata));
            }
            if (platformCount != 1) {
                throw new IOException("Batch must contain exactly one selected platform archive.");
            }
            return new Result(reports);
        } catch (IOException | RuntimeException failure) {
            for (File directory : safeDirectories) {
                try { deleteTree(directory); } catch (IOException cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            try {
                journal.advance(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED);
            } catch (IOException | RuntimeException journalFailure) {
                failure.addSuppressed(journalFailure);
            }
            throw failure;
        }
    }

    private static Scan scanTree(File directory) throws IOException {
        Scan scan = new Scan();
        scanDirectory(directory, scan);
        return scan;
    }

    private static void scanDirectory(File directory, Scan scan) throws IOException {
        if (Files.isSymbolicLink(directory.toPath())) throw new IOException("Symbolic links are not allowed in extracted packages.");
        File[] children = directory.listFiles();
        if (children == null) throw new IOException("Cannot enumerate extracted package directory.");
        for (File child : children) {
            if (Files.isSymbolicLink(child.toPath())) throw new IOException("Symbolic links are not allowed in extracted packages.");
            File canonical = child.getCanonicalFile();
            String prefix = directory.getCanonicalPath() + File.separator;
            if (!canonical.getPath().startsWith(prefix)) throw new IOException("Extracted path escapes package directory.");
            if (child.isDirectory()) {
                scanDirectory(child, scan);
            } else if (child.isFile()) {
                scan.fileCount++;
                if (scan.fileCount > MAX_FILES) throw new IOException("Extracted package has too many files.");
                long size = child.length();
                if (size < 0 || size > MAX_FILE_BYTES || scan.totalBytes > MAX_TOTAL_BYTES - size) {
                    throw new IOException("Extracted package exceeds file or total-size limits.");
                }
                scan.totalBytes += size;
                if ("platform.txt".equals(child.getName())) scan.platformMetadata.add(child);
            } else {
                throw new IOException("Extracted package contains a non-regular filesystem entry.");
            }
        }
    }

    private static void deleteTree(File file) throws IOException {
        if (!file.exists()) return;
        if (file.isDirectory() && !Files.isSymbolicLink(file.toPath())) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("Cannot enumerate extracted package for cleanup.");
            for (File child : children) deleteTree(child);
        }
        if (!file.delete()) throw new IOException("Cannot clean extracted package path: " + file.getName());
    }

    private static final class Scan {
        int fileCount;
        long totalBytes;
        final List<File> platformMetadata = new ArrayList<>();
    }
}

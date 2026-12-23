package org.airysdark.apide;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

/**
 * Preflight validation for staged Arduino archives.
 *
 * Currently supports only the existing bounded ZIP inspector policy (100 MiB compressed,
 * 200 MiB expanded). Other formats, including tar.gz/tar.bz2, are rejected rather than guessed.
 * This class never extracts, activates, or executes archive contents.
 */
public final class ArduinoArtifactBatchValidator {
    public static final class ValidatedArtifact {
        public final String artifactId;
        public final File archive;
        public final int entryCount;
        public final int fileCount;
        public final long expandedBytes;

        private ValidatedArtifact(String artifactId, File archive,
                CustomPackageArchiveInspector.Report report) {
            this.artifactId = artifactId;
            this.archive = archive;
            this.entryCount = report.entryCount;
            this.fileCount = report.fileCount;
            this.expandedBytes = report.expandedBytes;
        }
    }

    public static final class Result {
        public final List<ValidatedArtifact> artifacts;

        private Result(List<ValidatedArtifact> artifacts) {
            this.artifacts = Collections.unmodifiableList(new ArrayList<>(artifacts));
        }
    }

    private ArduinoArtifactBatchValidator() { }

    public static Result validate(ArduinoArtifactBatchStager.Result staged,
            CustomPackageInstallJournal journal) throws IOException {
        if (staged == null || journal == null) {
            throw new IllegalArgumentException("Staged batch and install journal are required.");
        }
        CustomPackageInstallJournal.Transaction tx = journal.read();
        if (tx == null || tx.stage != CustomPackageInstallJournal.Stage.STAGED) {
            throw new IOException("Journal must be in STAGED state before archive validation.");
        }
        List<ValidatedArtifact> validated = new ArrayList<>();
        try {
            if (staged.artifacts.isEmpty()) throw new IOException("Staged batch contains no artifacts.");
            File stagingRoot = new File(tx.stagingPath).getCanonicalFile();
            File destinationRoot = new File(tx.destinationPath).getCanonicalFile();
            String stagingPrefix = stagingRoot.getPath() + File.separator;
            Set<String> artifactIds = new HashSet<>();
            Set<String> archivePaths = new HashSet<>();
            for (ArduinoArtifactBatchStager.StagedArtifact artifact : staged.artifacts) {
                if (artifact == null || artifact.file == null || !artifact.file.isFile()) {
                    throw new IOException("A staged archive is missing.");
                }
                if (artifact.artifactId == null || !artifact.artifactId.matches("[A-Za-z0-9._-]{1,100}")
                        || !artifactIds.add(artifact.artifactId)) {
                    throw new IOException("Staged batch contains an invalid or duplicate artifact ID.");
                }
                File canonicalArchive = artifact.file.getCanonicalFile();
                if (!archivePaths.add(canonicalArchive.getPath())) {
                    throw new IOException("Staged batch references the same archive more than once.");
                }
                if (Files.isSymbolicLink(artifact.file.toPath())
                        || !canonicalArchive.getPath().startsWith(stagingPrefix)
                        || canonicalArchive.equals(destinationRoot)
                        || canonicalArchive.getPath().startsWith(destinationRoot.getPath() + File.separator)) {
                    throw new IOException("Staged archive must be a regular file inside the transaction staging directory.");
                }
                if (artifact.file.length() != artifact.sizeBytes) {
                    throw new IOException("Staged archive size changed after download: " + artifact.artifactId);
                }
                if (artifact.expectedSha256 == null
                        || !artifact.expectedSha256.matches("(?i)[0-9a-f]{64}")) {
                    throw new IOException("Expected SHA-256 is missing or invalid for " + artifact.artifactId);
                }
                if (!artifact.expectedSha256.equalsIgnoreCase(ArduinoArtifactDownloader.hashFile(artifact.file))) {
                    throw new IOException("Staged archive SHA-256 changed after download: " + artifact.artifactId);
                }
                if (!isZip(artifact.file)) {
                    throw new IOException("Unsupported Arduino archive format for " + artifact.artifactId
                            + "; only bounded ZIP archives are currently supported.");
                }
                CustomPackageArchiveInspector.Report report =
                        CustomPackageArchiveInspector.inspect(artifact.file);
                validated.add(new ValidatedArtifact(artifact.artifactId, artifact.file, report));
            }
            journal.advance(CustomPackageInstallJournal.Stage.VALIDATED);
            return new Result(validated);
        } catch (IOException | RuntimeException failure) {
            try {
                journal.advance(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED);
            } catch (IOException | RuntimeException journalFailure) {
                failure.addSuppressed(journalFailure);
            }
            throw failure;
        }
    }

    private static boolean isZip(File file) throws IOException {
        if (file.length() < 4) return false;
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            int a = input.read();
            int b = input.read();
            int c = input.read();
            int d = input.read();
            // Standard ZIP local header, empty archive EOCD, or data-descriptor ZIP marker.
            return a == 'P' && b == 'K' && ((c == 3 && d == 4)
                    || (c == 5 && d == 6) || (c == 7 && d == 8));
        }
    }
}

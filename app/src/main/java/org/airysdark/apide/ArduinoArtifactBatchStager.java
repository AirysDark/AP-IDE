package org.airysdark.apide;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

/**
 * Stages a selected Arduino platform and its exact resolved tool dependencies.
 * This is deliberately not an installer: it never extracts, activates, or executes archives.
 */
public final class ArduinoArtifactBatchStager {
    public static final class StagedArtifact {
        public final String artifactId;
        public final File file;
        public final long sizeBytes;
        public final String expectedSha256;

        private StagedArtifact(String artifactId, File file, long sizeBytes) {
            this(artifactId, file, sizeBytes, null);
        }

        private StagedArtifact(String artifactId, File file, long sizeBytes, String expectedSha256) {
            this.artifactId = artifactId;
            this.file = file;
            this.sizeBytes = sizeBytes;
            this.expectedSha256 = expectedSha256;
        }
    }

    public static final class Result {
        public final List<StagedArtifact> artifacts;
        public final CustomPackageInstallJournal.Stage journalStage;

        private Result(List<StagedArtifact> artifacts, CustomPackageInstallJournal.Stage journalStage) {
            this.artifacts = Collections.unmodifiableList(new ArrayList<>(artifacts));
            this.journalStage = journalStage;
        }
    }

    private ArduinoArtifactBatchStager() { }

    public static Result stage(ArduinoPlatformCatalog.PlatformVersion platform,
            ArduinoToolDependencyResolver.Resolution tools, File stagingDirectory,
            File destinationDirectory, CustomPackageInstallJournal journal) throws IOException {
        if (platform == null || tools == null || stagingDirectory == null
                || destinationDirectory == null || journal == null) {
            throw new IllegalArgumentException("Platform, tool resolution, staging/destination paths and journal are required.");
        }
        if (!ArduinoPlatformCatalog.isInstallMetadataComplete(platform)) {
            throw new IOException("Platform archive metadata is incomplete or unsafe.");
        }
        if (!tools.isComplete()) {
            throw new IOException("Tool dependencies are unresolved or have incomplete/unsafe metadata.");
        }

        List<Request> requests = new ArrayList<>();
        requests.add(new Request("platform-" + safe(platform.packageId) + "-"
                + safe(platform.name) + "-" + safe(platform.version),
                ArduinoArtifactMetadata.parse(platform.url, platform.checksum, platform.sizeBytes)));
        for (ArduinoToolDependencyResolver.ToolArtifact tool : tools.resolved) {
            ArduinoArtifactMetadata metadata = ArduinoArtifactMetadata.parse(
                    tool.url, tool.checksum, tool.sizeBytes);
            if (metadata == null) throw new IOException("Tool archive metadata failed strict validation: " + tool.key());
            requests.add(new Request("tool-" + safe(tool.packageId) + "-" + safe(tool.name)
                    + "-" + safe(tool.version) + "-" + safe(tool.host), metadata));
        }

        Set<String> requestIds = new HashSet<>();
        for (Request request : requests) {
            if (request.id.length() > 100 || !request.id.matches("[A-Za-z0-9._-]{1,100}")) {
                throw new IOException("Generated artifact identifier is invalid.");
            }
            if (!requestIds.add(request.id)) {
                throw new IOException("Resolved platform/tool metadata generates duplicate artifact IDs; no downloads were started.");
            }
            if (request.metadata == null || request.metadata.sizeBytes > ArduinoArtifactDownloader.DEFAULT_MAX_ARTIFACT_BYTES) {
                throw new IOException("An archive exceeds the default staging limit; no downloads were started.");
            }
        }

        journal.begin(platform.packageId, platform.version, stagingDirectory, destinationDirectory);
        List<StagedArtifact> staged = new ArrayList<>();
        try {
            for (Request request : requests) {
                File file = ArduinoArtifactDownloader.download(stagingDirectory, request.id, request.metadata);
                staged.add(new StagedArtifact(request.id, file, request.metadata.sizeBytes, request.metadata.sha256));
            }
            journal.advance(CustomPackageInstallJournal.Stage.STAGED);
            return new Result(staged, CustomPackageInstallJournal.Stage.STAGED);
        } catch (IOException | RuntimeException failure) {
            try {
                journal.advance(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED);
            } catch (IOException | RuntimeException journalFailure) {
                failure.addSuppressed(journalFailure);
            }
            throw failure;
        }
    }

    static boolean hasUniqueArtifactIds(List<String> ids) {
        if (ids == null) return false;
        Set<String> unique = new HashSet<>();
        for (String id : ids) if (id == null || !unique.add(id)) return false;
        return true;
    }

    private static String safe(String value) {
        if (value == null) return "unknown";
        String normalized = value.replaceAll("[^A-Za-z0-9._-]", "_");
        return normalized.isEmpty() ? "unknown" : normalized;
    }

    private static final class Request {
        final String id;
        final ArduinoArtifactMetadata metadata;
        Request(String id, ArduinoArtifactMetadata metadata) {
            this.id = id;
            this.metadata = metadata;
        }
    }
}

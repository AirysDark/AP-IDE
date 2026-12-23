package org.airysdark.apide;

import java.io.File;
import java.io.IOException;

/**
 * Runs the non-installing preparation stages for a previously staged Arduino core batch.
 *
 * The pipeline verifies archive bytes, extracts into isolated staging, and checks the resulting
 * package layout. It never activates files, changes executable permissions, or runs tool binaries.
 */
public final class ArduinoCorePreparationPipeline {
    public static final class Result {
        public final ArduinoArtifactBatchValidator.Result validatedArchives;
        public final ArduinoCoreArchiveExtractor.Result extractedArchives;
        public final ArduinoExtractedPackageValidator.Result packageReports;

        private Result(ArduinoArtifactBatchValidator.Result validatedArchives,
                ArduinoCoreArchiveExtractor.Result extractedArchives,
                ArduinoExtractedPackageValidator.Result packageReports) {
            this.validatedArchives = validatedArchives;
            this.extractedArchives = extractedArchives;
            this.packageReports = packageReports;
        }
    }

    private ArduinoCorePreparationPipeline() { }

    /**
     * Validate, extract, and structurally inspect an existing STAGED batch in order.
     * The caller remains responsible for download staging; this method is not an installer.
     */
    public static Result prepare(ArduinoArtifactBatchStager.Result staged,
            CustomPackageInstallJournal journal, File extractionRoot) throws IOException {
        if (staged == null || journal == null || extractionRoot == null) {
            throw new IllegalArgumentException("Staged batch, journal and extraction root are required.");
        }
        if (staged.journalStage != CustomPackageInstallJournal.Stage.STAGED || staged.artifacts.isEmpty()) {
            throw new IOException("A non-empty batch recorded as STAGED is required.");
        }
        CustomPackageInstallJournal.Transaction transaction = journal.read();
        if (transaction == null || transaction.stage != CustomPackageInstallJournal.Stage.STAGED) {
            throw new IOException("A durable STAGED transaction is required before core preparation.");
        }
        ArduinoArtifactBatchValidator.Result validated =
                ArduinoArtifactBatchValidator.validate(staged, journal);
        ArduinoCoreArchiveExtractor.Result extracted =
                ArduinoCoreArchiveExtractor.extractValidatedBatch(staged, validated, journal, extractionRoot);
        ArduinoExtractedPackageValidator.Result packages =
                ArduinoExtractedPackageValidator.validate(staged, extracted, journal);
        CustomPackageInstallJournal.Transaction completed = journal.read();
        if (completed == null || completed.stage != CustomPackageInstallJournal.Stage.EXTRACTED) {
            throw new IOException("Preparation did not finish in the EXTRACTED state.");
        }
        return new Result(validated, extracted, packages);
    }
}

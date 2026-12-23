package org.airysdark.apide;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Read-only assessment of an interrupted package-install transaction.
 *
 * This advisor never deletes staging data, changes the journal, or modifies installed files.
 * Callers must present the assessment and obtain an explicit recovery decision before cleanup.
 */
public final class CustomPackageInstallRecoveryAdvisor {
    public enum Status {
        NO_PENDING_TRANSACTION,
        STAGING_ONLY,
        ACTIVATION_MAY_BE_PARTIAL,
        COMMITTED_NEEDS_VERIFICATION,
        ROLLBACK_REQUIRED,
        INVALID_JOURNAL_OR_PATHS
    }

    public static final class Assessment {
        public final Status status;
        public final CustomPackageInstallJournal.Transaction transaction;
        public final boolean stagingExists;
        public final boolean destinationExists;
        public final String explanation;

        private Assessment(Status status, CustomPackageInstallJournal.Transaction transaction,
                boolean stagingExists, boolean destinationExists, String explanation) {
            this.status = status;
            this.transaction = transaction;
            this.stagingExists = stagingExists;
            this.destinationExists = destinationExists;
            this.explanation = explanation;
        }

        public boolean requiresUserDecision() {
            return status != Status.NO_PENDING_TRANSACTION;
        }
    }

    private CustomPackageInstallRecoveryAdvisor() { }

    public static Assessment inspect(CustomPackageInstallJournal journal) {
        if (journal == null) {
            throw new IllegalArgumentException("Install journal is required.");
        }
        final CustomPackageInstallJournal.Transaction tx;
        try {
            tx = journal.read();
        } catch (IOException | RuntimeException invalid) {
            return new Assessment(Status.INVALID_JOURNAL_OR_PATHS, null, false, false,
                    "The install journal cannot be trusted. Preserve its contents and inspect it before taking recovery action.");
        }
        if (tx == null) {
            return new Assessment(Status.NO_PENDING_TRANSACTION, null, false, false,
                    "No install transaction is recorded.");
        }

        final File staging;
        final File destination;
        try {
            staging = new File(tx.stagingPath).getCanonicalFile();
            destination = new File(tx.destinationPath).getCanonicalFile();
            Path stagingPath = staging.toPath();
            Path destinationPath = destination.toPath();
            if (stagingPath.equals(destinationPath) || stagingPath.startsWith(destinationPath)
                    || destinationPath.startsWith(stagingPath)) {
                return invalid(tx, "Staging and destination paths overlap; do not modify either path automatically.");
            }
            if (!staging.isAbsolute() || !destination.isAbsolute()) {
                return invalid(tx, "Transaction paths are not absolute; do not modify either path automatically.");
            }
        } catch (IOException | RuntimeException invalid) {
            return invalid(tx, "Transaction paths cannot be resolved safely; do not modify either path automatically.");
        }

        boolean stagingExists = staging.exists();
        boolean destinationExists = destination.exists();
        switch (tx.stage) {
            case PREPARED:
            case STAGED:
            case VALIDATED:
            case EXTRACTED:
                return new Assessment(Status.STAGING_ONLY, tx, stagingExists, destinationExists,
                        "Activation has not been recorded. Preserve the journal; staged data may be discarded only after an explicit path-checked recovery decision.");
            case ACTIVATION_STARTED:
                return new Assessment(Status.ACTIVATION_MAY_BE_PARTIAL, tx, stagingExists, destinationExists,
                        "Activation may have stopped partway through. Do not retry or delete files automatically; reconcile installed files against verified ownership records first.");
            case COMMITTED:
                return new Assessment(Status.COMMITTED_NEEDS_VERIFICATION, tx, stagingExists, destinationExists,
                        "The journal says activation committed. Verify the installed package and ownership record before clearing the journal.");
            case ROLLBACK_REQUIRED:
                return new Assessment(Status.ROLLBACK_REQUIRED, tx, stagingExists, destinationExists,
                        "The transaction recorded a failure. Preserve remaining data and reconcile the destination before cleanup.");
            default:
                return invalid(tx, "Unknown transaction state; no automatic recovery is safe.");
        }
    }

    private static Assessment invalid(CustomPackageInstallJournal.Transaction tx, String explanation) {
        return new Assessment(Status.INVALID_JOURNAL_OR_PATHS, tx, false, false, explanation);
    }
}

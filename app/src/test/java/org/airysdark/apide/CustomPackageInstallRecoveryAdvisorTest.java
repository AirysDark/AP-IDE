package org.airysdark.apide;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class CustomPackageInstallRecoveryAdvisorTest {
    @Test public void reportsNoTransactionWithoutMutation() throws Exception {
        File root = Files.createTempDirectory("apide-recovery-none-").toFile();
        try {
            CustomPackageInstallJournal journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
            CustomPackageInstallRecoveryAdvisor.Assessment result =
                    CustomPackageInstallRecoveryAdvisor.inspect(journal);
            assertEquals(CustomPackageInstallRecoveryAdvisor.Status.NO_PENDING_TRANSACTION, result.status);
            assertFalse(result.requiresUserDecision());
            assertFalse(new File(root, "journal.properties").exists());
        } finally { deleteTree(root); }
    }

    @Test public void identifiesPartialActivationWithoutChangingJournalOrFiles() throws Exception {
        File root = Files.createTempDirectory("apide-recovery-partial-").toFile();
        try {
            File staging = new File(root, "staging");
            File destination = new File(root, "installed");
            assertTrue(staging.mkdir());
            assertTrue(destination.mkdir());
            File sentinel = new File(destination, "keep.txt");
            Files.write(sentinel.toPath(), "keep".getBytes("UTF-8"));
            CustomPackageInstallJournal journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
            journal.begin("example", "1.0", staging, destination);
            journal.advance(CustomPackageInstallJournal.Stage.STAGED);
            journal.advance(CustomPackageInstallJournal.Stage.VALIDATED);
            journal.advance(CustomPackageInstallJournal.Stage.EXTRACTED);
            journal.advance(CustomPackageInstallJournal.Stage.ACTIVATION_STARTED);

            CustomPackageInstallRecoveryAdvisor.Assessment result =
                    CustomPackageInstallRecoveryAdvisor.inspect(journal);
            assertEquals(CustomPackageInstallRecoveryAdvisor.Status.ACTIVATION_MAY_BE_PARTIAL, result.status);
            assertTrue(result.requiresUserDecision());
            assertTrue(result.stagingExists);
            assertTrue(result.destinationExists);
            assertEquals("keep", new String(Files.readAllBytes(sentinel.toPath()), "UTF-8"));
            assertEquals(CustomPackageInstallJournal.Stage.ACTIVATION_STARTED, journal.read().stage);
        } finally { deleteTree(root); }
    }

    @Test public void refusesOverlappingJournalPaths() throws Exception {
        File root = Files.createTempDirectory("apide-recovery-overlap-").toFile();
        try {
            File staging = new File(root, "tree");
            File destination = new File(staging, "installed");
            assertTrue(staging.mkdir());
            CustomPackageInstallJournal journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
            journal.begin("example", "1.0", staging, destination);
            CustomPackageInstallRecoveryAdvisor.Assessment result =
                    CustomPackageInstallRecoveryAdvisor.inspect(journal);
            assertEquals(CustomPackageInstallRecoveryAdvisor.Status.INVALID_JOURNAL_OR_PATHS, result.status);
            assertTrue(result.requiresUserDecision());
            assertTrue(staging.isDirectory());
        } finally { deleteTree(root); }
    }

    private static void deleteTree(File file) throws IOException {
        if (!file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        Files.deleteIfExists(file.toPath());
    }
}

package org.airysdark.apide;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.io.FileOutputStream;
import java.util.Properties;

import static org.junit.Assert.*;

public class CustomPackageInstallRecoveryAdvisorTest {
    @Test public void reportsNoTransactionWithoutMutation() throws Exception {
        File root = Files.createTempDirectory("apide-recovery-none-").toFile();
        try {
            File journalFile = new File(root, "journal.properties");
            CustomPackageInstallRecoveryAdvisor.Assessment result =
                    CustomPackageInstallRecoveryAdvisor.inspect(new CustomPackageInstallJournal(journalFile));
            assertEquals(CustomPackageInstallRecoveryAdvisor.Status.NO_PENDING_TRANSACTION, result.status);
            assertFalse(result.requiresUserDecision());
            assertFalse(journalFile.exists());
        } finally { deleteTree(root); }
    }

    @Test public void identifiesPartialActivationWithoutChangingJournalOrFiles() throws Exception {
        Fixture f = new Fixture();
        try {
            assertTrue(f.destination.mkdir());
            File sentinel = new File(f.destination, "keep.txt");
            Files.write(sentinel.toPath(), "keep".getBytes("UTF-8"));
            f.advanceTo(CustomPackageInstallJournal.Stage.ACTIVATION_STARTED);
            CustomPackageInstallRecoveryAdvisor.Assessment result =
                    CustomPackageInstallRecoveryAdvisor.inspect(f.journal);
            assertEquals(CustomPackageInstallRecoveryAdvisor.Status.ACTIVATION_MAY_BE_PARTIAL, result.status);
            assertTrue(result.requiresUserDecision());
            assertTrue(result.stagingExists);
            assertTrue(result.destinationExists);
            assertEquals("keep", new String(Files.readAllBytes(sentinel.toPath()), "UTF-8"));
            assertEquals(CustomPackageInstallJournal.Stage.ACTIVATION_STARTED, f.journal.read().stage);
        } finally { f.delete(); }
    }

    @Test public void identifiesCommittedTransactionAsNeedingVerification() throws Exception {
        Fixture f = new Fixture();
        try {
            f.advanceTo(CustomPackageInstallJournal.Stage.COMMITTED);
            CustomPackageInstallRecoveryAdvisor.Assessment result =
                    CustomPackageInstallRecoveryAdvisor.inspect(f.journal);
            assertEquals(CustomPackageInstallRecoveryAdvisor.Status.COMMITTED_NEEDS_VERIFICATION, result.status);
            assertTrue(result.requiresUserDecision());
            assertTrue(result.explanation.contains("Verify"));
        } finally { f.delete(); }
    }

    @Test public void refusesOverlappingJournalPaths() throws Exception {
        File root = Files.createTempDirectory("apide-recovery-overlap-").toFile();
        try {
            File staging = new File(root, "tree");
            File destination = new File(staging, "installed");
            assertTrue(staging.mkdir());
            File journalFile = new File(root, "journal.properties");
            Properties legacy = new Properties();
            legacy.setProperty("formatVersion", "1");
            legacy.setProperty("packageId", "example");
            legacy.setProperty("version", "1.0");
            legacy.setProperty("stagingPath", staging.getCanonicalPath());
            legacy.setProperty("destinationPath", destination.getCanonicalPath());
            legacy.setProperty("stage", CustomPackageInstallJournal.Stage.PREPARED.name());
            try (FileOutputStream output = new FileOutputStream(journalFile)) {
                legacy.store(output, "Simulated legacy overlapping transaction");
            }
            CustomPackageInstallJournal journal = new CustomPackageInstallJournal(journalFile);
            byte[] journalBefore = Files.readAllBytes(journalFile.toPath());
            CustomPackageInstallRecoveryAdvisor.Assessment result =
                    CustomPackageInstallRecoveryAdvisor.inspect(journal);
            assertEquals(CustomPackageInstallRecoveryAdvisor.Status.INVALID_JOURNAL_OR_PATHS, result.status);
            assertTrue(result.requiresUserDecision());
            assertTrue(staging.isDirectory());
            assertArrayEquals(journalBefore, Files.readAllBytes(journalFile.toPath()));
        } finally { deleteTree(root); }
    }

    @Test public void reportsMalformedJournalWithoutChangingIt() throws Exception {
        File root = Files.createTempDirectory("apide-recovery-bad-journal-").toFile();
        try {
            File journalFile = new File(root, "journal.properties");
            Files.write(journalFile.toPath(), "formatVersion=bad\n".getBytes("UTF-8"));
            byte[] before = Files.readAllBytes(journalFile.toPath());
            CustomPackageInstallRecoveryAdvisor.Assessment result =
                    CustomPackageInstallRecoveryAdvisor.inspect(new CustomPackageInstallJournal(journalFile));
            assertEquals(CustomPackageInstallRecoveryAdvisor.Status.INVALID_JOURNAL_OR_PATHS, result.status);
            assertArrayEquals(before, Files.readAllBytes(journalFile.toPath()));
        } finally { deleteTree(root); }
    }

    private static final class Fixture {
        final File root;
        final File staging;
        final File destination;
        final CustomPackageInstallJournal journal;
        Fixture() throws Exception {
            root = Files.createTempDirectory("apide-recovery-").toFile();
            staging = new File(root, "staging");
            destination = new File(root, "installed");
            assertTrue(staging.mkdir());
            journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
            journal.begin("example", "1.0", staging, destination);
        }
        void advanceTo(CustomPackageInstallJournal.Stage stage) throws Exception {
            if (stage.ordinal() >= CustomPackageInstallJournal.Stage.STAGED.ordinal()) journal.advance(CustomPackageInstallJournal.Stage.STAGED);
            if (stage.ordinal() >= CustomPackageInstallJournal.Stage.VALIDATED.ordinal()) journal.advance(CustomPackageInstallJournal.Stage.VALIDATED);
            if (stage.ordinal() >= CustomPackageInstallJournal.Stage.EXTRACTED.ordinal()) journal.advance(CustomPackageInstallJournal.Stage.EXTRACTED);
            if (stage.ordinal() >= CustomPackageInstallJournal.Stage.ACTIVATION_STARTED.ordinal()) journal.advance(CustomPackageInstallJournal.Stage.ACTIVATION_STARTED);
            if (stage == CustomPackageInstallJournal.Stage.COMMITTED) journal.advance(CustomPackageInstallJournal.Stage.COMMITTED);
        }
        void delete() throws IOException { deleteTree(root); }
    }

    private static void deleteTree(File file) throws IOException {
        if (!file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        Files.deleteIfExists(file.toPath());
    }
}

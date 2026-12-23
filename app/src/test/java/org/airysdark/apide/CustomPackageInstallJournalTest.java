package org.airysdark.apide;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class CustomPackageInstallJournalTest {
    @Test
    public void persistsTransactionAndStageAcrossJournalInstances() throws Exception {
        File root = Files.createTempDirectory("apide-journal-").toFile();
        try {
            File staging = new File(root, "staging");
            File destination = new File(root, "installed");
            assertTrue(staging.mkdir());
            CustomPackageInstallJournal first = new CustomPackageInstallJournal(new File(root, "install.properties"));
            first.begin("org.airysdark.apide.max", "1.2.0", staging, destination);
            first.advance(CustomPackageInstallJournal.Stage.STAGED);
            first.advance(CustomPackageInstallJournal.Stage.VALIDATED);
            first.advance(CustomPackageInstallJournal.Stage.EXTRACTED);

            CustomPackageInstallJournal.Transaction recovered =
                    new CustomPackageInstallJournal(new File(root, "install.properties")).read();
            assertNotNull(recovered);
            assertEquals("org.airysdark.apide.max", recovered.packageId);
            assertEquals("1.2.0", recovered.version);
            assertEquals(staging.getCanonicalPath(), recovered.stagingPath);
            assertEquals(destination.getCanonicalPath(), recovered.destinationPath);
            assertEquals(CustomPackageInstallJournal.Stage.EXTRACTED, recovered.stage);
        } finally { deleteTree(root); }
    }

    @Test
    public void refusesSecondTransactionAndInvalidTransitions() throws Exception {
        File root = Files.createTempDirectory("apide-journal-transition-").toFile();
        try {
            File staging = new File(root, "staging");
            assertTrue(staging.mkdir());
            CustomPackageInstallJournal journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
            journal.begin("org.airysdark.apide.max", "1.0.0", staging, new File(root, "installed"));
            try {
                journal.begin("org.airysdark.apide.max", "2.0.0", staging, new File(root, "installed-v2"));
                fail("Only one transaction may be in flight");
            } catch (IllegalStateException expected) { assertNotNull(expected.getMessage()); }
            try {
                journal.advance(CustomPackageInstallJournal.Stage.VALIDATED);
                fail("Cannot skip STAGED");
            } catch (IllegalStateException expected) { assertNotNull(expected.getMessage()); }
            journal.advance(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED);
            assertEquals(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED, journal.read().stage);
        } finally { deleteTree(root); }
    }

    @Test
    public void committedJournalCannotBeAdvancedOrMarkedForRollback() throws Exception {
        File root = Files.createTempDirectory("apide-journal-committed-").toFile();
        try {
            File staging = new File(root, "staging");
            assertTrue(staging.mkdir());
            CustomPackageInstallJournal journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
            journal.begin("org.airysdark.apide.max", "1.0.0", staging, new File(root, "installed"));
            journal.advance(CustomPackageInstallJournal.Stage.STAGED);
            journal.advance(CustomPackageInstallJournal.Stage.VALIDATED);
            journal.advance(CustomPackageInstallJournal.Stage.EXTRACTED);
            journal.advance(CustomPackageInstallJournal.Stage.ACTIVATION_STARTED);
            journal.advance(CustomPackageInstallJournal.Stage.COMMITTED);
            try {
                journal.advance(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED);
                fail("Committed transaction cannot transition to rollback-required");
            } catch (IllegalStateException expected) { assertNotNull(expected.getMessage()); }
            journal.clear();
            assertNull(journal.read());
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsMalformedJournal() throws Exception {
        File root = Files.createTempDirectory("apide-journal-malformed-").toFile();
        try {
            File file = new File(root, "journal.properties");
            Files.write(file.toPath(), "formatVersion=1\npackageId=bad id\n".getBytes("UTF-8"));
            try {
                new CustomPackageInstallJournal(file).read();
                fail("Malformed journal should be rejected");
            } catch (IOException expected) { assertNotNull(expected.getMessage()); }
        } finally { deleteTree(root); }
    }

    private void deleteTree(File file) throws IOException {
        if (!file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        Files.deleteIfExists(file.toPath());
    }
}

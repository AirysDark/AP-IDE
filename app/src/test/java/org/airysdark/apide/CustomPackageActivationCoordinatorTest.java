package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import static org.junit.Assert.*;

public class CustomPackageActivationCoordinatorTest {
    @Test public void installsMappedFilesAndCommitsOnlyAfterVerification() throws Exception {
        Fixture f = new Fixture();
        File source = new File(f.staging, "extracted/source.txt");
        assertTrue(source.getParentFile().mkdirs());
        Files.write(source.toPath(), "hello".getBytes("UTF-8"));
        CustomPackageActivationCoordinator.Result result = CustomPackageActivationCoordinator.activate(
                Arrays.asList(new CustomPackageActivationCoordinator.InstallFile(source, "hardware/test/source.txt")),
                f.journal);
        assertEquals(1, result.files.size());
        assertEquals("hello", new String(Files.readAllBytes(new File(f.destination,
                "hardware/test/source.txt").toPath()), "UTF-8"));
        assertEquals(CustomPackageInstallJournal.Stage.COMMITTED, f.journal.read().stage);
        assertEquals(5, result.files.get(0).sizeBytes);
        f.delete();
    }

    @Test public void writesOwnershipManifestBeforeCommittingTransaction() throws Exception {
        Fixture f = new Fixture();
        File source = new File(f.staging, "source.txt");
        Files.write(source.toPath(), "owned".getBytes("UTF-8"));
        File manifestFile = new File(f.root, "ownership.json");
        CustomPackageActivationCoordinator.Result result =
                CustomPackageActivationCoordinator.activateWithOwnershipManifest(
                        Arrays.asList(new CustomPackageActivationCoordinator.InstallFile(source, "src/source.txt")),
                        f.journal, manifestFile);
        assertTrue(manifestFile.isFile());
        CustomPackageFileOwnershipManifest manifest = CustomPackageFileOwnershipManifest.parse(
                new String(Files.readAllBytes(manifestFile.toPath()), "UTF-8"));
        assertEquals("example", manifest.packageId);
        assertEquals("1.0", manifest.version);
        assertTrue(CustomPackageOwnershipVerifier.verify(f.destination, manifest).isValid());
        assertEquals(CustomPackageInstallJournal.Stage.COMMITTED, f.journal.read().stage);
        assertEquals(1, result.files.size());
        f.delete();
    }

    @Test public void refusesExistingOwnershipManifestBeforeActivatingFiles() throws Exception {
        Fixture f = new Fixture();
        File source = new File(f.staging, "source.txt");
        Files.write(source.toPath(), "owned".getBytes("UTF-8"));
        File manifestFile = new File(f.root, "ownership.json");
        Files.write(manifestFile.toPath(), "keep".getBytes("UTF-8"));
        try {
            CustomPackageActivationCoordinator.activateWithOwnershipManifest(
                    Arrays.asList(new CustomPackageActivationCoordinator.InstallFile(source, "src/source.txt")),
                    f.journal, manifestFile);
            fail("Existing manifest must not be replaced");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("already exists"));
        }
        assertEquals("keep", new String(Files.readAllBytes(manifestFile.toPath()), "UTF-8"));
        assertFalse(f.destination.exists());
        assertEquals(CustomPackageInstallJournal.Stage.EXTRACTED, f.journal.read().stage);
        f.delete();
    }

    @Test public void refusesPreexistingDestinationWithoutChangingIt() throws Exception {
        Fixture f = new Fixture();
        File source = new File(f.staging, "source.txt");
        Files.write(source.toPath(), "new".getBytes("UTF-8"));
        assertTrue(f.destination.mkdirs());
        File target = new File(f.destination, "source.txt");
        Files.write(target.toPath(), "old".getBytes("UTF-8"));
        try {
            CustomPackageActivationCoordinator.activate(Arrays.asList(
                    new CustomPackageActivationCoordinator.InstallFile(source, "source.txt")), f.journal);
            fail("Existing files must not be overwritten");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("overwrite"));
        }
        assertEquals("old", new String(Files.readAllBytes(target.toPath()), "UTF-8"));
        assertEquals(CustomPackageInstallJournal.Stage.EXTRACTED, f.journal.read().stage);
        f.delete();
    }

    @Test public void rejectsTraversalAndDuplicateDestinations() throws Exception {
        Fixture f = new Fixture();
        File source = new File(f.staging, "source.txt");
        Files.write(source.toPath(), "data".getBytes("UTF-8"));
        try {
            CustomPackageActivationCoordinator.activate(Arrays.asList(
                    new CustomPackageActivationCoordinator.InstallFile(source, "../outside.txt")), f.journal);
            fail("Traversal must be rejected");
        } catch (IOException expected) { assertNotNull(expected.getMessage()); }
        try {
            CustomPackageActivationCoordinator.activate(Arrays.asList(
                    new CustomPackageActivationCoordinator.InstallFile(source, "a.txt"),
                    new CustomPackageActivationCoordinator.InstallFile(source, "A.TXT")), f.journal);
            fail("Case-colliding destinations must be rejected");
        } catch (IOException expected) { assertTrue(expected.getMessage().contains("duplicate")); }
        assertEquals(CustomPackageInstallJournal.Stage.EXTRACTED, f.journal.read().stage);
        f.delete();
    }

    private static final class Fixture {
        final File root;
        final File staging;
        final File destination;
        final CustomPackageInstallJournal journal;
        Fixture() throws Exception {
            root = Files.createTempDirectory("apide-activation-").toFile();
            staging = new File(root, "staging");
            destination = new File(root, "installed");
            assertTrue(staging.mkdir());
            journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
            journal.begin("example", "1.0", staging, destination);
            journal.advance(CustomPackageInstallJournal.Stage.STAGED);
            journal.advance(CustomPackageInstallJournal.Stage.VALIDATED);
            journal.advance(CustomPackageInstallJournal.Stage.EXTRACTED);
        }
        void delete() throws IOException {
            java.nio.file.Path p = root.toPath();
            try (java.util.stream.Stream<java.nio.file.Path> paths = Files.walk(p)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (IOException e) { throw new RuntimeException(e); }
                });
            }
        }
    }
}

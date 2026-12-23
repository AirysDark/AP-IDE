package org.airysdark.apide;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.*;

public class CustomPackageOwnershipManifestStoreTest {
    @Test public void writesVerifiableManifestAndDoesNotReplaceIt() throws Exception {
        File root = Files.createTempDirectory("apide-manifest-store-").toFile();
        try {
            File staging = new File(root, "staging");
            File destination = new File(root, "installed");
            assertTrue(staging.mkdir());
            File source = new File(staging, "source.txt");
            Files.write(source.toPath(), "hello".getBytes("UTF-8"));
            CustomPackageInstallJournal journal = new CustomPackageInstallJournal(new File(root, "journal.properties"));
            journal.begin("org.example.test", "1.0.0", staging, destination);
            journal.advance(CustomPackageInstallJournal.Stage.STAGED);
            journal.advance(CustomPackageInstallJournal.Stage.VALIDATED);
            journal.advance(CustomPackageInstallJournal.Stage.EXTRACTED);

            CustomPackageActivationCoordinator.Result result = CustomPackageActivationCoordinator.activate(
                    Arrays.asList(new CustomPackageActivationCoordinator.InstallFile(source, "src/source.txt")),
                    journal);
            File manifestFile = new File(root, "ownership.json");
            CustomPackageOwnershipManifestStore.writeNew(manifestFile, "org.example.test", "1.0.0", result.files);

            CustomPackageFileOwnershipManifest manifest = CustomPackageFileOwnershipManifest.parse(
                    new String(Files.readAllBytes(manifestFile.toPath()), "UTF-8"));
            assertEquals("org.example.test", manifest.packageId);
            assertEquals("1.0.0", manifest.version);
            assertTrue(CustomPackageOwnershipVerifier.verify(destination, manifest).isValid());

            byte[] original = Files.readAllBytes(manifestFile.toPath());
            try {
                CustomPackageOwnershipManifestStore.writeNew(manifestFile, "org.example.test", "2.0.0", result.files);
                fail("Existing manifest must not be replaced");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("pre-existing"));
            }
            assertArrayEquals(original, Files.readAllBytes(manifestFile.toPath()));
        } finally {
            try (java.util.stream.Stream<java.nio.file.Path> paths = Files.walk(root.toPath())) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (IOException e) { throw new RuntimeException(e); }
                });
            }
        }
    }
}

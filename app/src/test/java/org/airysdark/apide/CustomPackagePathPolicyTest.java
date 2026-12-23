package org.airysdark.apide;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class CustomPackagePathPolicyTest {
    @Test
    public void acceptsNewVersionDestinationInsidePrivateInstallRoot() throws Exception {
        File root = Files.createTempDirectory("apide-path-policy-").toFile();
        try {
            File files = new File(root, "files");
            File packageRoot = new File(files, "custom-packages");
            File staging = new File(packageRoot, "staging");
            File installed = new File(packageRoot, "installed");
            assertTrue(files.mkdir());
            assertTrue(packageRoot.mkdir());
            assertTrue(staging.mkdir());
            assertTrue(installed.mkdir());

            CustomPackagePathPolicy.validateNewInstall(files, staging, installed,
                    new File(installed, "org.example.board-1.0.0"));
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsStagingOutsideExpectedPrivateDirectory() throws Exception {
        File root = createLayout();
        try {
            File files = new File(root, "files");
            File packageRoot = new File(files, "custom-packages");
            File installed = new File(packageRoot, "installed");
            File outside = new File(root, "outside-staging");
            assertTrue(outside.mkdir());
            try {
                CustomPackagePathPolicy.validateNewInstall(files, outside, installed,
                        new File(installed, "pkg-1"));
                fail("Outside staging must be rejected");
            } catch (IOException expected) { assertNotNull(expected.getMessage()); }
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsExistingDestinationAndSymlinkedPackageRoot() throws Exception {
        File root = createLayout();
        try {
            File files = new File(root, "files");
            File packageRoot = new File(files, "custom-packages");
            File staging = new File(packageRoot, "staging");
            File installed = new File(packageRoot, "installed");
            File destination = new File(installed, "pkg-1");
            assertTrue(destination.mkdir());
            try {
                CustomPackagePathPolicy.validateNewInstall(files, staging, installed, destination);
                fail("Existing destination must not be overwritten");
            } catch (IOException expected) { assertNotNull(expected.getMessage()); }

            File other = new File(root, "other");
            assertTrue(other.mkdir());
            File linkFiles = new File(root, "link-files");
            assertTrue(linkFiles.mkdir());
            File linkPackageRoot = new File(linkFiles, "custom-packages");
            try {
                Files.createSymbolicLink(linkPackageRoot.toPath(), other.toPath());
            } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
                return;
            }
            File linkStaging = new File(linkPackageRoot, "staging");
            File linkInstalled = new File(linkPackageRoot, "installed");
            assertTrue(linkStaging.mkdir());
            assertTrue(linkInstalled.mkdir());
            try {
                CustomPackagePathPolicy.validateNewInstall(linkFiles, linkStaging, linkInstalled,
                        new File(linkInstalled, "pkg-2"));
                fail("Symlinked package root must be rejected");
            } catch (IOException expected) { assertNotNull(expected.getMessage()); }
        } finally { deleteTree(root); }
    }

    private File createLayout() throws IOException {
        File root = Files.createTempDirectory("apide-path-policy-layout-").toFile();
        File files = new File(root, "files");
        File packageRoot = new File(files, "custom-packages");
        assertTrue(files.mkdir());
        assertTrue(packageRoot.mkdir());
        assertTrue(new File(packageRoot, "staging").mkdir());
        assertTrue(new File(packageRoot, "installed").mkdir());
        return root;
    }

    private void deleteTree(File file) throws IOException {
        if (!file.exists() && !Files.isSymbolicLink(file.toPath())) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        Files.deleteIfExists(file.toPath());
    }
}

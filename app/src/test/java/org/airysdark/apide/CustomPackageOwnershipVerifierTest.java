package org.airysdark.apide;

import org.json.JSONException;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.FileVisitResult;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

import static org.junit.Assert.*;

public class CustomPackageOwnershipVerifierTest {
    private static final String HELLO_SHA256 =
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824";

    @Test
    public void acceptsFileWithMatchingSizeAndDigest() throws Exception {
        File root = Files.createTempDirectory("apide-owner-verify-").toFile();
        try {
            File file = new File(root, "src/Example.h");
            assertTrue(file.getParentFile().mkdirs());
            Files.write(file.toPath(), "hello".getBytes("UTF-8"));
            CustomPackageOwnershipVerifier.Report report =
                    CustomPackageOwnershipVerifier.verify(root, manifest("src/Example.h", 5, HELLO_SHA256));
            assertTrue(report.issues.toString(), report.isValid());
        } finally { deleteTree(root); }
    }

    @Test
    public void reportsDigestMismatchAndMissingFile() throws Exception {
        File root = Files.createTempDirectory("apide-owner-verify-bad-").toFile();
        try {
            File file = new File(root, "present.h");
            Files.write(file.toPath(), "world".getBytes("UTF-8"));
            CustomPackageOwnershipVerifier.Report mismatch =
                    CustomPackageOwnershipVerifier.verify(root, manifest("present.h", 5, HELLO_SHA256));
            assertFalse(mismatch.isValid());
            assertTrue(mismatch.issues.get(0).contains("SHA-256"));

            CustomPackageOwnershipVerifier.Report missing =
                    CustomPackageOwnershipVerifier.verify(root, manifest("missing.h", 5, HELLO_SHA256));
            assertFalse(missing.isValid());
            assertTrue(missing.issues.get(0).contains("missing"));
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsSymlinkedOwnedFile() throws Exception {
        File parent = Files.createTempDirectory("apide-owner-verify-link-").toFile();
        File root = new File(parent, "root");
        assertTrue(root.mkdir());
        File outside = new File(parent, "outside.h");
        Files.write(outside.toPath(), "hello".getBytes("UTF-8"));
        try {
            File link = new File(root, "linked.h");
            try {
                Files.createSymbolicLink(link.toPath(), outside.toPath());
            } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
                return;
            }
            CustomPackageOwnershipVerifier.Report report =
                    CustomPackageOwnershipVerifier.verify(root, manifest("linked.h", 5, HELLO_SHA256));
            assertFalse(report.isValid());
            assertTrue(report.issues.get(0).contains("symbolic links"));
        } finally { deleteTree(parent); }
    }

    @Test
    public void rejectsMissingRoot() throws Exception {
        File parent = Files.createTempDirectory("apide-owner-verify-root-").toFile();
        try {
            File missing = new File(parent, "does-not-exist");
            CustomPackageOwnershipVerifier.Report report =
                    CustomPackageOwnershipVerifier.verify(missing, manifest("file.h", 5, HELLO_SHA256));
            assertFalse(report.isValid());
            assertTrue(report.issues.get(0).contains("root"));
        } finally { deleteTree(parent); }
    }

    private CustomPackageFileOwnershipManifest manifest(String path, long size, String hash)
            throws JSONException {
        String json = "{\"packageId\":\"org.airysdark.apide.max\",\"version\":\"1.0.0\","
                + "\"files\":[{\"path\":\"" + path + "\",\"sizeBytes\":" + size
                + ",\"sha256\":\"" + hash + "\"}]}";
        return CustomPackageFileOwnershipManifest.parse(json);
    }

    private void deleteTree(File file) throws IOException {
        Path root = file.toPath();
        if (!Files.exists(root, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) throws IOException {
                Files.deleteIfExists(path);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException error) throws IOException {
                if (error != null) throw error;
                Files.deleteIfExists(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}

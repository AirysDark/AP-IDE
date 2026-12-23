package org.airysdark.apide;

import org.json.JSONException;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

public class CustomPackageArchiveExtractorTest {
    @Test
    public void extractsVerifiedArchiveIntoNewStagingDirectory() throws Exception {
        byte[] archiveBytes = zip("library/src/library.cpp", "void setup() {}");
        File archive = writeTemp(archiveBytes);
        File root = freshDirectory();
        try {
            CustomBoardPackageManifest.Artifact artifact = artifact(archiveBytes);
            File extracted = CustomPackageArchiveExtractor.extractVerifiedArchive(archive, artifact, root);
            assertTrue(extracted.isDirectory());
            assertEquals("void setup() {}", read(new File(extracted, "library/src/library.cpp")));
            assertTrue(new File(root, "test-library.extracting").isDirectory());
        } finally {
            deleteTree(root);
            assertTrue(archive.delete());
        }
    }

    @Test
    public void rejectsArchiveWhoseDigestNoLongerMatches() throws Exception {
        byte[] archiveBytes = zip("library/src/library.cpp", "source");
        File archive = writeTemp(archiveBytes);
        File root = freshDirectory();
        try {
            CustomBoardPackageManifest.Artifact artifact = artifact(archiveBytes);
            try (java.io.RandomAccessFile file = new java.io.RandomAccessFile(archive, "rw")) {
                long last = file.length() - 1;
                file.seek(last);
                int original = file.read();
                file.seek(last);
                file.write(original ^ 0x01);
            }
            try {
                CustomPackageArchiveExtractor.extractVerifiedArchive(archive, artifact, root);
                fail("Expected digest mismatch to be rejected");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("SHA-256"));
            }
            assertEquals(0, root.list().length);
        } finally {
            deleteTree(root);
            assertTrue(archive.delete());
        }
    }

    @Test
    public void rejectsExistingDestinationWithoutOverwritingIt() throws Exception {
        byte[] archiveBytes = zip("library/src/library.cpp", "source");
        File archive = writeTemp(archiveBytes);
        File root = freshDirectory();
        try {
            File existing = new File(root, "test-library.extracting");
            assertTrue(existing.mkdir());
            File sentinel = new File(existing, "keep.txt");
            try (FileOutputStream out = new FileOutputStream(sentinel)) {
                out.write("keep".getBytes(StandardCharsets.UTF_8));
            }
            try {
                CustomPackageArchiveExtractor.extractVerifiedArchive(archive, artifact(archiveBytes), root);
                fail("Expected existing staging destination to be rejected");
            } catch (IOException expected) {
                assertNotNull(expected.getMessage());
            }
            assertEquals("keep", read(sentinel));
        } finally {
            deleteTree(root);
            assertTrue(archive.delete());
        }
    }

    @Test
    public void rejectsTraversalArchiveBeforeWritingAnything() throws Exception {
        byte[] archiveBytes = zip("../outside.txt", "bad");
        File archive = writeTemp(archiveBytes);
        File root = freshDirectory();
        try {
            try {
                CustomPackageArchiveExtractor.extractVerifiedArchive(archive, artifact(archiveBytes), root);
                fail("Expected traversal to be rejected");
            } catch (IOException expected) {
                assertNotNull(expected.getMessage());
            }
            assertEquals(0, root.list().length);
        } finally {
            deleteTree(root);
            assertTrue(archive.delete());
        }
    }

    @Test
    public void combinedExtractionRejectsAndCleansInvalidLibraryLayout() throws Exception {
        byte[] archiveBytes = zip("README.md", "not a library");
        File archive = writeTemp(archiveBytes);
        File root = freshDirectory();
        try {
            try {
                CustomPackageArchiveExtractor.extractAndValidateLibrary(
                        archive, artifact(archiveBytes), root);
                fail("Expected invalid library layout to be rejected");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("layout validation"));
            }
            assertEquals(0, root.list().length);
        } finally {
            deleteTree(root);
            assertTrue(archive.delete());
        }
    }

    private CustomBoardPackageManifest.Artifact artifact(byte[] bytes) throws JSONException, Exception {
        String json = "{"
                + "\"schemaVersion\":1,"
                + "\"packageId\":\"org.airysdark.apide.test-package\","
                + "\"displayName\":\"Test package\","
                + "\"version\":\"1.0.0\","
                + "\"packageType\":\"ap-ide-board-support\","
                + "\"targets\":[{\"boardId\":\"test-board\",\"features\":[\"display\"]}],"
                + "\"artifacts\":[{\"id\":\"test-library\",\"kind\":\"arduino-library-archive\","
                + "\"url\":\"https://packages.example.org/test.zip\",\"sha256\":\"" + sha256(bytes)
                + "\",\"sizeBytes\":" + bytes.length + "}],"
                + "\"minimumApIdeVersion\":\"0.1.0\",\"license\":\"MIT\"}";
        return CustomBoardPackageManifest.parse(json).artifacts.get(0);
    }

    private byte[] zip(String name, String body) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream output = new ZipOutputStream(bytes)) {
            output.putNextEntry(new ZipEntry(name));
            output.write(body.getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        return bytes.toByteArray();
    }

    private File writeTemp(byte[] bytes) throws IOException {
        File file = File.createTempFile("apide-extractor-", ".zip");
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(bytes); }
        return file;
    }

    private File freshDirectory() throws IOException {
        File file = File.createTempFile("apide-extractor-", ".tmp");
        if (!file.delete() || !file.mkdir()) throw new IOException("Cannot create test directory.");
        return file;
    }

    private String read(File file) throws IOException {
        return new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private String sha256(byte[] bytes) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder out = new StringBuilder();
        for (byte b : hash) out.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return out.toString();
    }

    private void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}

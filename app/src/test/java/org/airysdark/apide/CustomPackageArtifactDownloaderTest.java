package org.airysdark.apide;

import org.json.JSONException;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;

import static org.junit.Assert.*;

public class CustomPackageArtifactDownloaderTest {
    @Test
    public void downloadsAndVerifiesCorrectArtifact() throws Exception {
        byte[] bytes = "small verified package".getBytes("UTF-8");
        File root = freshDirectory();
        try {
            CustomBoardPackageManifest.Artifact artifact = artifact(bytes, sha256(bytes), bytes.length);
            File result = download(root, artifact, 200, bytes, bytes.length);
            assertTrue(result.isFile());
            assertEquals(bytes.length, result.length());
            assertEquals(sha256(bytes), sha256(java.nio.file.Files.readAllBytes(result.toPath())));
            assertFalse(new File(root, "test-library.part").exists());
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsDigestMismatchAndDeletesPartialFile() throws Exception {
        byte[] bytes = "tampered".getBytes("UTF-8");
        File root = freshDirectory();
        try {
            CustomBoardPackageManifest.Artifact artifact = artifact(bytes, repeat('0', 64), bytes.length);
            expectFailure(root, artifact, 200, bytes, bytes.length);
            assertFalse(new File(root, "test-library.part").exists());
            assertNoVerifiedFile(root);
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsShortResponse() throws Exception {
        byte[] declared = "expected-size".getBytes("UTF-8");
        byte[] actual = "short".getBytes("UTF-8");
        File root = freshDirectory();
        try {
            CustomBoardPackageManifest.Artifact artifact = artifact(declared, sha256(declared), declared.length);
            expectFailure(root, artifact, 200, actual, actual.length);
            assertNoVerifiedFile(root);
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsOversizedResponse() throws Exception {
        byte[] declared = "small".getBytes("UTF-8");
        byte[] actual = "small plus extra".getBytes("UTF-8");
        File root = freshDirectory();
        try {
            CustomBoardPackageManifest.Artifact artifact = artifact(declared, sha256(declared), declared.length);
            expectFailure(root, artifact, 200, actual, -1);
            assertNoVerifiedFile(root);
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsRedirectAndHttpError() throws Exception {
        byte[] bytes = "package".getBytes("UTF-8");
        File root = freshDirectory();
        try {
            CustomBoardPackageManifest.Artifact artifact = artifact(bytes, sha256(bytes), bytes.length);
            expectFailure(root, artifact, 302, bytes, bytes.length);
            expectFailure(root, artifact, 503, bytes, bytes.length);
            assertNoVerifiedFile(root);
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsInterruptedStreamAndDeletesPartialFile() throws Exception {
        byte[] declared = "complete payload".getBytes("UTF-8");
        byte[] partial = "partial".getBytes("UTF-8");
        File root = freshDirectory();
        try {
            CustomBoardPackageManifest.Artifact artifact = artifact(declared, sha256(declared), declared.length);
            try {
                CustomPackageArtifactDownloader.downloadAndVerify(root, artifact,
                        url -> new FakeConnection(url, 200, partial, -1, true));
                fail("Expected interrupted stream to fail");
            } catch (IOException expected) {
                assertNotNull(expected.getMessage());
            }
            assertFalse(new File(root, "test-library.part").exists());
            assertNoVerifiedFile(root);
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsMismatchedContentLength() throws Exception {
        byte[] bytes = "package".getBytes("UTF-8");
        File root = freshDirectory();
        try {
            CustomBoardPackageManifest.Artifact artifact = artifact(bytes, sha256(bytes), bytes.length);
            expectFailure(root, artifact, 200, bytes, bytes.length + 1);
            assertNoVerifiedFile(root);
        } finally { deleteTree(root); }
    }

    private File download(File root, CustomBoardPackageManifest.Artifact artifact,
            int status, byte[] body, long contentLength) throws IOException {
        return CustomPackageArtifactDownloader.downloadAndVerify(root, artifact,
                url -> new FakeConnection(url, status, body, contentLength));
    }

    private void expectFailure(File root, CustomBoardPackageManifest.Artifact artifact,
            int status, byte[] body, long contentLength) throws Exception {
        try {
            download(root, artifact, status, body, contentLength);
            fail("Expected download to be rejected");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    private CustomBoardPackageManifest.Artifact artifact(byte[] body, String digest, long size)
            throws JSONException {
        String json = "{"
                + "\"schemaVersion\":1,"
                + "\"packageId\":\"org.airysdark.apide.test-package\","
                + "\"displayName\":\"Test package\","
                + "\"version\":\"1.0.0\","
                + "\"packageType\":\"ap-ide-board-support\","
                + "\"targets\":[{\"boardId\":\"test-board\",\"features\":[\"display\"]}],"
                + "\"artifacts\":[{\"id\":\"test-library\",\"kind\":\"arduino-library-archive\","
                + "\"url\":\"https://packages.example.org/test.zip\",\"sha256\":\"" + digest
                + "\",\"sizeBytes\":" + size + "}],"
                + "\"minimumApIdeVersion\":\"0.1.0\",\"license\":\"MIT\"}";
        return CustomBoardPackageManifest.parse(json).artifacts.get(0);
    }

    private File freshDirectory() throws IOException {
        File temp = File.createTempFile("apide-downloader-", ".tmp");
        if (!temp.delete() || !temp.mkdirs()) throw new IOException("Cannot create test directory.");
        return temp;
    }

    private void assertNoVerifiedFile(File root) {
        File[] files = root.listFiles();
        if (files == null) return;
        for (File file : files) assertFalse(file.getName().endsWith(".verified"));
    }

    private void deleteTree(File root) {
        File[] children = root.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        root.delete();
    }

    private String sha256(byte[] bytes) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder result = new StringBuilder();
        for (byte b : hash) result.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return result.toString();
    }

    private String repeat(char c, int count) {
        StringBuilder out = new StringBuilder(count);
        for (int i = 0; i < count; i++) out.append(c);
        return out.toString();
    }

    private static final class FakeConnection extends HttpURLConnection {
        private final int status;
        private final byte[] body;
        private final long contentLength;
        private final boolean interruptAfterBody;

        FakeConnection(URL url, int status, byte[] body, long contentLength) {
            this(url, status, body, contentLength, false);
        }

        FakeConnection(URL url, int status, byte[] body, long contentLength, boolean interruptAfterBody) {
            super(url);
            this.status = status;
            this.body = body;
            this.contentLength = contentLength;
            this.interruptAfterBody = interruptAfterBody;
        }

        @Override public void connect() { connected = true; }
        @Override public void disconnect() { connected = false; }
        @Override public boolean usingProxy() { return false; }
        @Override public int getResponseCode() { return status; }
        @Override public long getContentLengthLong() { return contentLength; }
        @Override public int getContentLength() { return contentLength < 0 ? -1 : (int) contentLength; }
        @Override public java.io.InputStream getInputStream() throws IOException {
            if (status != HTTP_OK) throw new IOException("No response body for HTTP error.");
            if (!interruptAfterBody) return new ByteArrayInputStream(body);
            return new java.io.InputStream() {
                private boolean delivered;
                @Override public int read() throws IOException {
                    if (!delivered) {
                        delivered = true;
                        return body.length == 0 ? -1 : body[0] & 0xff;
                    }
                    throw new IOException("Simulated interrupted network stream.");
                }
                @Override public int read(byte[] buffer, int offset, int length) throws IOException {
                    if (!delivered) {
                        delivered = true;
                        int count = Math.min(length, body.length);
                        System.arraycopy(body, 0, buffer, offset, count);
                        return count;
                    }
                    throw new IOException("Simulated interrupted network stream.");
                }
            };
        }
    }
}

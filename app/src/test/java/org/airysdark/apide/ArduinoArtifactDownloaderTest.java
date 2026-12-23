package org.airysdark.apide;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import static org.junit.Assert.*;

public class ArduinoArtifactDownloaderTest {
    @Test public void rejectsUnsafeIdsAndLimitsBeforeNetwork() throws Exception {
        File root = Files.createTempDirectory("apide-artifact-test").toFile();
        ArduinoArtifactMetadata metadata = metadata("abc", 12);
        try {
            ArduinoArtifactDownloader.download(root, "../escape", metadata, 100,
                    url -> { throw new AssertionError("Network must not be opened"); });
            fail("Expected invalid artifact ID");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Artifact ID"));
        }
        try {
            ArduinoArtifactDownloader.download(root, "core", metadata, 10,
                    url -> { throw new AssertionError("Network must not be opened"); });
            fail("Expected size rejection");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("safety limit"));
        }
    }

    @Test public void rejectsNullInputs() throws Exception {
        try {
            ArduinoArtifactDownloader.download(null, "core", null, 10,
                    url -> { throw new AssertionError("Network must not be opened"); });
            fail("Expected invalid input");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void downloadsAndCachesOnlyDigestVerifiedBytes() throws Exception {
        byte[] bytes = "trusted archive bytes".getBytes(StandardCharsets.UTF_8);
        File root = Files.createTempDirectory("apide-artifact-success").toFile();
        ArduinoArtifactMetadata metadata = metadata(bytes, bytes.length);
        File result = ArduinoArtifactDownloader.download(root, "core-1", metadata, 100,
                url -> new FakeConnection(url, bytes, HttpURLConnection.HTTP_OK, bytes.length));
        assertTrue(result.isFile());
        assertArrayEquals(bytes, Files.readAllBytes(result.toPath()));
        File cached = ArduinoArtifactDownloader.download(root, "core-1", metadata, 100,
                url -> { throw new AssertionError("Verified cache should avoid network"); });
        assertEquals(result.getCanonicalPath(), cached.getCanonicalPath());
    }

    @Test public void rejectsDigestMismatchAndRemovesPartialFile() throws Exception {
        byte[] actual = "altered archives".getBytes(StandardCharsets.UTF_8);
        byte[] expected = "expected archive".getBytes(StandardCharsets.UTF_8);
        File root = Files.createTempDirectory("apide-artifact-mismatch").toFile();
        ArduinoArtifactMetadata metadata = metadata(expected, expected.length);
        try {
            ArduinoArtifactDownloader.download(root, "core-2", metadata, 100,
                    url -> new FakeConnection(url, actual, HttpURLConnection.HTTP_OK, actual.length));
            fail("Expected digest/length rejection");
        } catch (IOException expectedFailure) {
            assertTrue(expectedFailure.getMessage().contains("byte count")
                    || expectedFailure.getMessage().contains("SHA-256"));
        }
        File[] files = root.listFiles();
        assertNotNull(files);
        for (File file : files) assertFalse(file.getName().endsWith(".part"));
        for (File file : files) assertFalse(file.getName().endsWith(".verified"));
    }

    @Test public void rejectsNonOkResponseAndWrongContentLength() throws Exception {
        byte[] bytes = "archive".getBytes(StandardCharsets.UTF_8);
        File root = Files.createTempDirectory("apide-artifact-http").toFile();
        ArduinoArtifactMetadata metadata = metadata(bytes, bytes.length);
        try {
            ArduinoArtifactDownloader.download(root, "http-error", metadata, 100,
                    url -> new FakeConnection(url, bytes, 302, bytes.length));
            fail("Expected redirect rejection");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("HTTP 302"));
        }
        try {
            ArduinoArtifactDownloader.download(root, "length-error", metadata, 100,
                    url -> new FakeConnection(url, bytes, 200, bytes.length + 1));
            fail("Expected content length rejection");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("content length"));
        }
    }

    private static ArduinoArtifactMetadata metadata(String value, long size) throws Exception {
        return metadata(value.getBytes(StandardCharsets.UTF_8), size);
    }

    private static ArduinoArtifactMetadata metadata(byte[] bytes, long size) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b & 0xff));
        return ArduinoArtifactMetadata.parse("https://example.test/archive.zip",
                "SHA-256:" + hex, size);
    }

    private static final class FakeConnection extends HttpURLConnection {
        private final byte[] bytes;
        private final int status;
        private final long contentLength;
        FakeConnection(URL url, byte[] bytes, int status, long contentLength) {
            super(url);
            this.bytes = bytes;
            this.status = status;
            this.contentLength = contentLength;
        }
        @Override public void connect() { connected = true; }
        @Override public int getResponseCode() { return status; }
        @Override public long getContentLengthLong() { return contentLength; }
        @Override public java.io.InputStream getInputStream() throws IOException {
            if (status != HTTP_OK) throw new IOException("not OK");
            return new ByteArrayInputStream(bytes);
        }
        @Override public void disconnect() { connected = false; }
        @Override public boolean usingProxy() { return false; }
    }
}

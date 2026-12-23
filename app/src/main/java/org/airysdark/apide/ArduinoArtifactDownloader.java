package org.airysdark.apide;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Downloads an Arduino package-index archive to a caller-supplied private staging directory.
 * Verifies byte count and SHA-256 before finalizing. Never extracts or executes the archive.
 */
public final class ArduinoArtifactDownloader {
    public static final long DEFAULT_MAX_ARTIFACT_BYTES = 512L * 1024L * 1024L;
    public static final long ABSOLUTE_MAX_ARTIFACT_BYTES = 1024L * 1024L * 1024L;
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int BUFFER_SIZE = 8192;

    interface ConnectionFactory {
        HttpURLConnection open(URL url) throws IOException;
    }

    private static final ConnectionFactory DEFAULT_CONNECTION_FACTORY =
            url -> (HttpURLConnection) url.openConnection();

    private ArduinoArtifactDownloader() { }

    public static File download(File privateStagingRoot, String artifactId,
            ArduinoArtifactMetadata metadata) throws IOException {
        return download(privateStagingRoot, artifactId, metadata, DEFAULT_MAX_ARTIFACT_BYTES,
                DEFAULT_CONNECTION_FACTORY);
    }

    static File download(File root, String artifactId, ArduinoArtifactMetadata metadata,
            long maxArtifactBytes, ConnectionFactory connectionFactory) throws IOException {
        if (root == null || metadata == null || connectionFactory == null) {
            throw new IllegalArgumentException("Staging root, metadata, and connection factory are required.");
        }
        if (artifactId == null || !artifactId.matches("[A-Za-z0-9._-]{1,100}")) {
            throw new IOException("Artifact ID must contain only letters, digits, dot, underscore, or hyphen.");
        }
        if (maxArtifactBytes <= 0 || maxArtifactBytes > ABSOLUTE_MAX_ARTIFACT_BYTES
                || metadata.sizeBytes <= 0 || metadata.sizeBytes > maxArtifactBytes) {
            throw new IOException("Artifact size exceeds the configured safety limit.");
        }
        ArduinoArtifactMetadata checked = ArduinoArtifactMetadata.parse(
                metadata.url, "SHA-256:" + metadata.sha256, metadata.sizeBytes);
        if (checked == null) throw new IOException("Artifact metadata failed validation.");

        if (!root.exists() && !root.mkdirs()) throw new IOException("Cannot create staging directory.");
        if (!root.isDirectory()) throw new IOException("Staging path is not a directory.");

        File temporary = new File(root, artifactId + ".part");
        File verified = new File(root, artifactId + "-" + metadata.sha256.toLowerCase(Locale.ROOT) + ".verified");
        if (verified.exists()) {
            if (verified.isFile() && verified.length() == metadata.sizeBytes
                    && metadata.sha256.equalsIgnoreCase(hashFile(verified))) return verified;
            if (!verified.delete()) throw new IOException("Cannot remove invalid cached archive.");
        }

        HttpURLConnection connection = null;
        try {
            URI uri = URI.create(metadata.url);
            connection = connectionFactory.open(uri.toURL());
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.connect();

            int response = connection.getResponseCode();
            if (response != HttpURLConnection.HTTP_OK) {
                throw new IOException("Archive server returned HTTP " + response + "; redirects are not followed.");
            }
            long contentLength = connection.getContentLengthLong();
            if (contentLength >= 0 && contentLength != metadata.sizeBytes) {
                throw new IOException("Server content length differs from the package index.");
            }

            MessageDigest digest = sha256();
            long total = 0;
            try (InputStream input = new BufferedInputStream(connection.getInputStream());
                 FileOutputStream output = new FileOutputStream(temporary, false)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (count == 0) continue;
                    if (total > metadata.sizeBytes - count || total > maxArtifactBytes - count) {
                        throw new IOException("Archive exceeded its declared size or configured limit.");
                    }
                    total += count;
                    digest.update(buffer, 0, count);
                    output.write(buffer, 0, count);
                }
                output.getFD().sync();
            }
            if (total != metadata.sizeBytes) throw new IOException("Downloaded byte count does not match metadata.");
            if (!metadata.sha256.equalsIgnoreCase(hex(digest.digest()))) {
                throw new IOException("Archive SHA-256 mismatch; download rejected.");
            }
            if (verified.exists() && !verified.delete()) throw new IOException("Cannot replace staged archive.");
            if (!temporary.renameTo(verified)) throw new IOException("Could not finalize verified archive.");
            return verified;
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is unavailable.", e);
        } finally {
            if (connection != null) connection.disconnect();
            if (temporary.exists()) temporary.delete();
        }
    }

    private static String hashFile(File file) throws IOException {
        try {
            MessageDigest digest = sha256();
            try (InputStream input = new BufferedInputStream(new FileInputStream(file))) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int count;
                while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
            }
            return hex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is unavailable.", e);
        }
    }

    private static MessageDigest sha256() throws NoSuchAlgorithmException {
        return MessageDigest.getInstance("SHA-256");
    }

    private static String hex(byte[] bytes) {
        StringBuilder value = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) value.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return value.toString();
    }
}

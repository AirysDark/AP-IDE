package org.airysdark.apide;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.File;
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
 * Downloads a single declared package artifact into app-private staging storage.
 * This class never extracts archives, executes downloaded content, or writes outside cacheDir.
 */
public final class CustomPackageArtifactDownloader {
    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 15000;
    private static final int BUFFER_SIZE = 8192;

    private CustomPackageArtifactDownloader() { }

    /**
     * Downloads and verifies an artifact declared by a validated manifest.
     * A failed transfer or digest mismatch deletes its temporary file.
     */
    public static File downloadAndVerify(Context context,
            CustomBoardPackageManifest.Artifact artifact) throws IOException {
        if (context == null || artifact == null) throw new IllegalArgumentException("Context and artifact are required.");
        if (artifact.sizeBytes <= 0
                || artifact.sizeBytes > CustomBoardPackageManifest.MAX_ARTIFACT_BYTES) {
            throw new IOException("Artifact size is outside the allowed limit.");
        }

        URI uri;
        try {
            uri = URI.create(artifact.url);
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid artifact URL.", e);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getFragment() != null) {
            throw new IOException("Artifact URL must be HTTPS and contain no credentials or fragment.");
        }

        File root = new File(context.getCacheDir(), "ap-ide-package-staging");
        if (!root.exists() && !root.mkdirs()) throw new IOException("Cannot create private staging directory.");
        if (!root.isDirectory()) throw new IOException("Staging path is not a directory.");

        String safeId = artifact.id.replaceAll("[^a-zA-Z0-9._-]", "_");
        File temporary = new File(root, safeId + ".part");
        File verified = new File(root, safeId + "-" + artifact.sha256.toLowerCase(Locale.ROOT) + ".verified");
        if (verified.exists() && verified.isFile() && verified.length() == artifact.sizeBytes) {
            // Re-hash cached files before reuse; filenames are not proof of integrity.
            if (artifact.sha256.equalsIgnoreCase(hashFile(verified))) return verified;
            if (!verified.delete()) throw new IOException("Cannot remove invalid cached artifact.");
        }

        HttpURLConnection connection = null;
        try {
            URL url = uri.toURL();
            connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.connect();

            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("Artifact server returned HTTP " + status + "; redirects are not followed.");
            }
            long declaredLength = connection.getContentLengthLong();
            if (declaredLength >= 0 && declaredLength != artifact.sizeBytes) {
                throw new IOException("Server content length does not match the manifest.");
            }

            MessageDigest digest = newSha256();
            long total = 0;
            try (InputStream input = new BufferedInputStream(connection.getInputStream());
                 FileOutputStream output = new FileOutputStream(temporary, false)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (count == 0) continue;
                    total += count;
                    if (total > artifact.sizeBytes
                            || total > CustomBoardPackageManifest.MAX_ARTIFACT_BYTES) {
                        throw new IOException("Artifact exceeded its declared size limit.");
                    }
                    digest.update(buffer, 0, count);
                    output.write(buffer, 0, count);
                }
                output.getFD().sync();
            }

            if (total != artifact.sizeBytes) {
                throw new IOException("Downloaded byte count does not match the manifest.");
            }
            String actualHash = toHex(digest.digest());
            if (!artifact.sha256.equalsIgnoreCase(actualHash)) {
                throw new IOException("SHA-256 mismatch; downloaded artifact rejected.");
            }
            if (verified.exists() && !verified.delete()) {
                throw new IOException("Cannot replace previous staged artifact.");
            }
            if (!temporary.renameTo(verified)) {
                throw new IOException("Could not atomically finalize verified artifact.");
            }
            return verified;
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is unavailable on this Android runtime.", e);
        } finally {
            if (connection != null) connection.disconnect();
            if (temporary.exists() && !temporary.delete()) {
                // Best-effort cleanup; never return an unverified temporary file.
            }
        }
    }

    private static String hashFile(File file) throws IOException {
        final MessageDigest digest;
        try {
            digest = newSha256();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is unavailable on this Android runtime.", e);
        }
        try (InputStream input = new BufferedInputStream(new java.io.FileInputStream(file))) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return toHex(digest.digest());
    }

    private static MessageDigest newSha256() throws NoSuchAlgorithmException {
        return MessageDigest.getInstance("SHA-256");
    }

    private static String toHex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return result.toString();
    }
}

package org.airysdark.apide;

import java.net.URI;
import java.util.Locale;

/** Strict validation and normalization for Arduino package-index archive metadata. */
public final class ArduinoArtifactMetadata {
    public final String url;
    public final String sha256;
    public final long sizeBytes;

    private ArduinoArtifactMetadata(String url, String sha256, long sizeBytes) {
        this.url = url;
        this.sha256 = sha256;
        this.sizeBytes = sizeBytes;
    }

    public static ArduinoArtifactMetadata parse(String urlText, String checksumText, long sizeBytes) {
        if (urlText == null || checksumText == null || sizeBytes <= 0) return null;
        String url = urlText.trim();
        String checksum = checksumText.trim();
        if (!checksum.matches("(?i)SHA-256:[0-9a-f]{64}")) return null;
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getHost().trim().isEmpty() || uri.getUserInfo() != null
                    || uri.getFragment() != null) return null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        return new ArduinoArtifactMetadata(url,
                checksum.substring("SHA-256:".length()).toLowerCase(Locale.ROOT), sizeBytes);
    }

    public static boolean isValid(String url, String checksum, long sizeBytes) {
        return parse(url, checksum, sizeBytes) != null;
    }
}

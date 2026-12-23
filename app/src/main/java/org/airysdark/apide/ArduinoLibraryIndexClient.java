package org.airysdark.apide;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Bounded HTTPS client for the public Arduino library index. */
public final class ArduinoLibraryIndexClient {
    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 20000;
    public static final int MAX_RESPONSE_BYTES = 32 * 1024 * 1024;

    private ArduinoLibraryIndexClient() { }

    public static String fetchIndexJson(String address) throws IOException {
        if (address == null || !address.startsWith("https://")) {
            throw new IOException("Library index URL must use HTTPS.");
        }
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "AP-IDE");
            int response = connection.getResponseCode();
            if (response < 200 || response >= 300) {
                throw new IOException(response >= 300 && response < 400
                        ? "Library index redirects are not followed for safety."
                        : "Library index returned HTTP " + response + ".");
            }
            long declaredLength = connection.getContentLengthLong();
            if (declaredLength > MAX_RESPONSE_BYTES) {
                throw new IOException("Library index exceeds the 32 MiB safety limit.");
            }
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int total = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (count > MAX_RESPONSE_BYTES - total) {
                        throw new IOException("Library index exceeds the 32 MiB safety limit.");
                    }
                    total += count;
                    output.write(buffer, 0, count);
                }
                if (declaredLength >= 0 && total != declaredLength) {
                    throw new IOException("Library index response length did not match its Content-Length.");
                }
                String body = new String(output.toByteArray(), StandardCharsets.UTF_8);
                org.json.JSONObject root;
                try {
                    root = new org.json.JSONObject(body);
                } catch (org.json.JSONException e) {
                    throw new IOException("Library index is not valid JSON.", e);
                }
                if (root.optJSONArray("libraries") == null) {
                    throw new IOException("Library index is missing its libraries array.");
                }
                return body;
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}

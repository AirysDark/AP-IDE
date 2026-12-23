package org.airysdark.apide;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Downloads and validates an Arduino Boards Manager package index. */
public final class ArduinoPackageIndexClient {
    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 15000;
    private static final int MAX_RESPONSE_BYTES = 5 * 1024 * 1024;

    private ArduinoPackageIndexClient() { }

    public static String fetchAndSummarize(String address) throws IOException, JSONException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "AP-IDE");

            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("HTTP " + status);
            }
            String body;
            try (InputStream input = connection.getInputStream()) {
                body = readLimited(input);
            }

            JSONObject root = new JSONObject(body);
            JSONArray packages = root.optJSONArray("packages");
            if (packages == null) {
                throw new JSONException("Missing 'packages' array");
            }

            int validPackages = 0;
            int platformCount = 0;
            StringBuilder summary = new StringBuilder();
            for (int i = 0; i < packages.length(); i++) {
                JSONObject item = packages.optJSONObject(i);
                if (item == null) continue;
                String name = item.optString("name", "").trim();
                if (name.isEmpty()) continue;
                validPackages++;
                if (summary.length() > 0) summary.append("\n");
                summary.append("• ").append(name);
                String maintainer = item.optString("maintainer", "").trim();
                if (!maintainer.isEmpty()) summary.append(" — ").append(maintainer);

                JSONArray platforms = item.optJSONArray("platforms");
                if (platforms != null) {
                    platformCount += platforms.length();
                    summary.append(" (").append(platforms.length()).append(" platform versions)");
                } else {
                    summary.append(" (no platform list)");
                }
            }
            if (validPackages == 0) {
                throw new JSONException("No valid packages found in 'packages' array");
            }
            return "HTTP " + status + " · Valid index\n"
                    + "Packages: " + validPackages + "\n"
                    + "Platform versions listed: " + platformCount + "\n\n"
                    + summary;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String readLimited(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > MAX_RESPONSE_BYTES) {
                throw new IOException("Package index exceeds the 5 MB safety limit");
            }
            output.write(buffer, 0, count);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }
}

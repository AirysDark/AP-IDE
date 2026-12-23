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

    /** Fetches one validated-size JSON index for cross-index catalogue merging. */
    public static String fetchIndexJson(String address) throws IOException, JSONException {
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
            if (status < 200 || status >= 300) throw new IOException("HTTP " + status);
            String body;
            try (InputStream input = connection.getInputStream()) {
                body = readLimited(input);
            }
            JSONObject root = new JSONObject(body);
            JSONArray packages = root.optJSONArray("packages");
            if (packages == null || packages.length() == 0) {
                throw new JSONException("Missing or empty 'packages' array");
            }
            return body;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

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
            int platformsShown = 0;
            final int maxPlatformsToShow = 80;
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
                if (platforms == null) {
                    summary.append(" (no platform list)");
                    continue;
                }
                platformCount += platforms.length();
                summary.append(" (").append(platforms.length()).append(" platform version(s))");
                for (int j = 0; j < platforms.length(); j++) {
                    if (platformsShown >= maxPlatformsToShow) continue;
                    JSONObject platform = platforms.optJSONObject(j);
                    if (platform == null) continue;
                    String platformName = platform.optString("name", "").trim();
                    String version = platform.optString("version", "").trim();
                    String architecture = platform.optString("architecture", "").trim();
                    summary.append("\n    - ")
                            .append(platformName.isEmpty() ? "(unnamed platform)" : platformName);
                    if (!version.isEmpty()) summary.append(" · ").append(version);
                    if (!architecture.isEmpty()) summary.append(" · ").append(architecture);
                    JSONArray boards = platform.optJSONArray("boards");
                    if (boards != null && boards.length() > 0) {
                        summary.append("\n      Boards: ");
                        int shown = Math.min(boards.length(), 8);
                        for (int k = 0; k < shown; k++) {
                            JSONObject board = boards.optJSONObject(k);
                            if (board == null) continue;
                            if (k > 0) summary.append(", ");
                            String boardName = board.optString("name", "").trim();
                            summary.append(boardName.isEmpty() ? "(unnamed)" : boardName);
                        }
                        if (boards.length() > shown) summary.append(", …");
                    }
                    platformsShown++;
                }
            }
            if (validPackages == 0) {
                throw new JSONException("No valid packages found in 'packages' array");
            }
            String suffix = platformCount > platformsShown
                    ? "\n\nShowing " + platformsShown + " of " + platformCount + " platform versions."
                    : "";
            return "HTTP " + status + " · Valid index\n"
                    + "Packages: " + validPackages + "\n"
                    + "Platform versions listed: " + platformCount + "\n\n"
                    + summary + suffix;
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

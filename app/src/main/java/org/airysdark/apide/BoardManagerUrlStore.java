package org.airysdark.apide;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Stores user-configured Arduino Boards Manager package-index URLs.
 *
 * This class only manages URL configuration. Fetching/parsing package indexes and
 * installing board platforms are separate build-system responsibilities.
 */
public final class BoardManagerUrlStore {
    private static final String PREFS_NAME = "ap_ide_board_manager";
    private static final String KEY_URLS = "additional_urls";
    /** Official Arduino AVR/board package index is always enabled and cannot be removed. */
    public static final String DEFAULT_URL = "https://downloads.arduino.cc/packages/package_index.json";

    private BoardManagerUrlStore() { }

    public static List<String> load(Context context) {
        String stored = preferences(context).getString(KEY_URLS, "");
        List<String> urls = new ArrayList<>();
        urls.add(DEFAULT_URL);
        if (stored == null || stored.trim().isEmpty()) return urls;
        for (String line : stored.split("\\n")) {
            String value = line.trim();
            if (!value.isEmpty() && isValidUrl(value) && !urls.contains(value)) {
                urls.add(value);
            }
        }
        return urls;
    }

    /**
     * Validates and persists additional URLs. The official default is always included by load().
     * @return null on success, otherwise a human-readable validation error.
     */
    public static String save(Context context, String input) {
        Set<String> unique = new LinkedHashSet<>();
        if (input != null) {
            for (String raw : input.split("\\n")) {
                String url = raw.trim();
                if (url.isEmpty()) continue;
                if (!isValidUrl(url)) {
                    return "Invalid URL: " + url
                            + "\nUse a complete http:// or https:// URL with a hostname.";
                }
                if (!DEFAULT_URL.equalsIgnoreCase(url)) unique.add(url);
            }
        }
        StringBuilder serialized = new StringBuilder();
        for (String url : unique) {
            if (serialized.length() > 0) serialized.append('\n');
            serialized.append(url);
        }
        preferences(context).edit().putString(KEY_URLS, serialized.toString()).apply();
        return null;
    }

    public static boolean isValidUrl(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        Uri uri = Uri.parse(value.trim());
        String scheme = uri.getScheme();
        String host = uri.getHost();
        return ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                && host != null && !host.trim().isEmpty()
                && uri.getUserInfo() == null;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}

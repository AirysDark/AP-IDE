package org.airysdark.apide;

import android.content.Context;
import android.content.SharedPreferences;

/** Stores the user's explicit execution-mode choice. Non-root is the safe default. */
public final class RootModeStore {
    private static final String PREFS = "ap_ide_execution_mode";
    private static final String KEY_ROOT_MODE = "root_mode";

    private RootModeStore() { }

    public static boolean isRootMode(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ROOT_MODE, false);
    }

    public static void setRootMode(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ROOT_MODE, enabled)
                .apply();
    }
}

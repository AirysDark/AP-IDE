package org.airysdark.apide;

import java.io.File;

/**
 * Non-invasive heuristic only: checks common su locations without executing su,
 * invoking a root manager, or triggering an authorization prompt.
 * A positive result does not prove that root is usable or authorized.
 */
public final class RootAccessChecker {
    private static final String[] COMMON_SU_PATHS = {
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/system/sbin/su",
            "/vendor/bin/su",
            "/su/bin/su",
            "/data/adb/magisk/su"
    };

    private RootAccessChecker() { }

    public static boolean hasRootIndicator() {
        for (String path : COMMON_SU_PATHS) {
            File candidate = new File(path);
            if (candidate.isFile() && candidate.canExecute()) return true;
        }
        return false;
    }
}

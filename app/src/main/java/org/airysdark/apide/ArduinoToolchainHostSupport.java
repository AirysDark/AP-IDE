package org.airysdark.apide;

/**
 * Conservative host classifier for Arduino tool archives.
 *
 * Matching an Android-looking host label is only a preliminary gate: archive contents and
 * executable ABI must still be inspected before a tool may be installed or launched.
 */
public final class ArduinoToolchainHostSupport {
    public enum HostKind {
        ANDROID_CANDIDATE,
        DESKTOP_LINUX,
        WINDOWS,
        MACOS,
        OTHER
    }

    private ArduinoToolchainHostSupport() { }

    public static HostKind classify(String host) {
        if (host == null) return HostKind.OTHER;
        String value = host.trim().toLowerCase(java.util.Locale.ROOT);
        if (value.isEmpty()) return HostKind.OTHER;

        // Require "android" as a complete host token. A substring such as "notandroid"
        // must not accidentally qualify an archive as an Android candidate.
        if (value.matches(".*(^|[-_.])android($|[-_.]).*")) {
            return HostKind.ANDROID_CANDIDATE;
        }
        if (value.contains("windows") || value.contains("mingw") || value.contains("msys")) {
            return HostKind.WINDOWS;
        }
        if (value.contains("darwin") || value.contains("apple") || value.contains("macos")) {
            return HostKind.MACOS;
        }
        if (value.contains("linux") || value.contains("gnu")) return HostKind.DESKTOP_LINUX;
        return HostKind.OTHER;
    }

    public static String compatibilityMessage(String host, String deviceAbi) {
        HostKind kind = classify(host);
        String abi = deviceAbi == null || deviceAbi.trim().isEmpty()
                ? "unknown Android ABI" : deviceAbi.trim();
        switch (kind) {
            case ANDROID_CANDIDATE:
                return "Host label suggests Android, but this is not proof of compatibility. "
                        + "The archive's executable format, CPU ABI (" + abi
                        + "), runtime dependencies, and tool launch behavior must be validated "
                        + "before installation or execution.";
            case DESKTOP_LINUX:
                return "Desktop Linux tool archives are not native Android executables. "
                        + "Do not install or launch this tool on Android without a separately "
                        + "validated compatibility environment.";
            case WINDOWS:
                return "Windows tool archives cannot run as native Android executables.";
            case MACOS:
                return "macOS tool archives cannot run as native Android executables.";
            case OTHER:
            default:
                return "The tool host is unknown or unsupported. Keep installation blocked until "
                        + "a compatible Android execution strategy is verified.";
        }
    }
}

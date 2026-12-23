package org.airysdark.apide;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Board metadata used to connect a selected board profile to a future core/build pipeline. */
public final class BoardProfileCatalog {
    public static final class Profile {
        public final String displayName;
        public final String architecture;
        public final String corePackage;
        public final String uploadHint;

        private Profile(String displayName, String architecture, String corePackage, String uploadHint) {
            this.displayName = displayName;
            this.architecture = architecture;
            this.corePackage = corePackage;
            this.uploadHint = uploadHint;
        }
    }

    private static final List<Profile> PROFILES = Collections.unmodifiableList(Arrays.asList(
            new Profile("Not selected", "unknown", "", ""),
            new Profile("Arduino Uno", "avr", "arduino:avr", "serial bootloader"),
            new Profile("Arduino Mega 2560", "avr", "arduino:avr", "serial bootloader"),
            new Profile("Arduino Nano", "avr", "arduino:avr", "serial bootloader"),
            new Profile("Arduino Leonardo", "avr", "arduino:avr", "USB bootloader"),
            new Profile("Arduino Uno R4", "renesas_uno", "arduino:renesas_uno", "USB / serial; board variant dependent"),
            new Profile("Arduino Due", "sam", "arduino:sam", "serial programming port"),
            new Profile("ESP8266", "xtensa-lx106", "esp8266:esp8266", "serial bootloader"),
            new Profile("ESP32", "xtensa / riscv", "esp32:esp32", "serial bootloader"),
            new Profile("STM32", "arm", "STMicroelectronics:stm32", "board and bootloader dependent")
    ));

    private BoardProfileCatalog() { }

    public static List<Profile> all() {
        return PROFILES;
    }

    public static String[] displayNames() {
        String[] names = new String[PROFILES.size()];
        for (int i = 0; i < PROFILES.size(); i++) names[i] = PROFILES.get(i).displayName;
        return names;
    }

    /** True when the profile has an explicit package mapping. */
    public static boolean hasMappedCore(Profile profile) {
        return profile != null && profile.corePackage != null && !profile.corePackage.isEmpty();
    }

    /** Check a persisted SDK selection against the selected board's package and architecture. */
    public static boolean matchesSelectedCore(Profile profile, String packageId, String architecture) {
        return matchesCorePackage(profile, packageId, architecture);
    }

    /** Match an index platform to the package:architecture hint stored by a board profile. */
    public static boolean matchesCorePackage(Profile profile, String packageId, String architecture) {
        if (profile == null || profile.corePackage == null || profile.corePackage.isEmpty()) return false;
        int separator = profile.corePackage.indexOf(':');
        if (separator <= 0 || separator == profile.corePackage.length() - 1) return false;
        String expectedPackage = profile.corePackage.substring(0, separator);
        String expectedArchitecture = profile.corePackage.substring(separator + 1);
        return expectedPackage.equalsIgnoreCase(packageId == null ? "" : packageId.trim())
                && expectedArchitecture.equalsIgnoreCase(architecture == null ? "" : architecture.trim());
    }

    /** Filter to exact core-package matches; an empty result means no matching index entry exists. */
    public static List<ArduinoPlatformCatalog.PlatformVersion> filterPlatforms(
            List<ArduinoPlatformCatalog.PlatformVersion> platforms, String boardName) {
        Profile profile = find(boardName);
        if (profile.corePackage.isEmpty()) return platforms;
        List<ArduinoPlatformCatalog.PlatformVersion> matching = new java.util.ArrayList<>();
        for (ArduinoPlatformCatalog.PlatformVersion platform : platforms) {
            if (matchesCorePackage(profile, platform.packageId, platform.architecture)) {
                matching.add(platform);
            }
        }
        return Collections.unmodifiableList(matching);
    }

    public static Profile find(String displayName) {
        if (displayName != null) {
            for (Profile profile : PROFILES) {
                if (profile.displayName.equals(displayName)) return profile;
            }
        }
        return PROFILES.get(0);
    }
}

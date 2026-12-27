package org.airysdark.apide;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Optional board hints for common boards. The package index remains the source of truth:
 * unknown/custom boards are resolved from each platform's published board metadata.
 */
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
            // ArduinoDroid-style board-family categories appear first in Board Type.
            // Family entries with a known package map to that package; "Arduino" is a
            // category label and intentionally does not claim one specific core.
            new Profile("Arduino", "avr", "arduino:avr", "select an AVR board variant before compiling"),
            new Profile("Arduino Uno", "avr", "arduino:avr", "serial bootloader"),
            new Profile("Arduino Mega 2560", "avr", "arduino:avr", "serial bootloader"),
            new Profile("Arduino Nano", "avr", "arduino:avr", "serial bootloader"),
            new Profile("Arduino Leonardo", "avr", "arduino:avr", "USB bootloader"),
            new Profile("Arduino Due", "sam", "arduino:sam", "serial programming port"),
            new Profile("Arduino R4", "renesas_uno", "arduino:renesas_uno", "USB / serial; board variant dependent"),
            new Profile("Arduino Uno R4", "renesas_uno", "arduino:renesas_uno", "USB / serial; board variant dependent"),
            new Profile("Digistump", "avr", "digistump:avr", "board and bootloader dependent"),
            new Profile("ESP32", "esp32", "esp32:esp32", "serial bootloader"),
            new Profile("ESP32C3", "esp32", "esp32:esp32", "serial bootloader; board variant dependent"),
            new Profile("ESP32C6", "esp32", "esp32:esp32", "serial bootloader; board variant dependent"),
            new Profile("ESP32S2", "esp32", "esp32:esp32", "serial bootloader; board variant dependent"),
            new Profile("ESP32S3", "esp32", "esp32:esp32", "serial bootloader; board variant dependent"),
            new Profile("ESP8266", "esp8266", "esp8266:esp8266", "serial bootloader"),
            new Profile("MiniCore", "avr", "MiniCore:avr", "board and bootloader dependent"),
            new Profile("STM32", "arm", "STMicroelectronics:stm32", "board and bootloader dependent")
    ));

    private BoardProfileCatalog() { }

    public static List<Profile> all() { return PROFILES; }

    public static String[] displayNames() {
        String[] names = new String[PROFILES.size()];
        for (int i = 0; i < PROFILES.size(); i++) names[i] = PROFILES.get(i).displayName;
        return names;
    }

    /** True when a common-board hint has an explicit package mapping. */
    public static boolean hasMappedCore(Profile profile) {
        return profile != null && profile.corePackage != null && !profile.corePackage.isEmpty();
    }

    public static boolean matchesSelectedCore(Profile profile, String packageId, String architecture) {
        return matchesCorePackage(profile, packageId, architecture);
    }

    /** Match a common-board hint to a package-index package and architecture. */
    public static boolean matchesCorePackage(Profile profile, String packageId, String architecture) {
        if (!hasMappedCore(profile)) return false;
        int separator = profile.corePackage.indexOf(':');
        if (separator <= 0 || separator == profile.corePackage.length() - 1) return false;
        String expectedPackage = profile.corePackage.substring(0, separator);
        String expectedArchitecture = profile.corePackage.substring(separator + 1);
        return expectedPackage.equalsIgnoreCase(packageId == null ? "" : packageId.trim())
                && expectedArchitecture.equalsIgnoreCase(architecture == null ? "" : architecture.trim());
    }

    /**
     * Resolve platforms for any board name. Known profiles use strict package+architecture
     * matching. Custom boards use the board names supplied by the package index; when an index
     * omits board metadata, retain the catalogue instead of hiding potentially valid cores.
     */
    public static List<ArduinoPlatformCatalog.PlatformVersion> filterPlatforms(
            List<ArduinoPlatformCatalog.PlatformVersion> platforms, String boardName) {
        Profile profile = find(boardName);
        if (hasMappedCore(profile)) {
            List<ArduinoPlatformCatalog.PlatformVersion> matching = new java.util.ArrayList<>();
            for (ArduinoPlatformCatalog.PlatformVersion platform : platforms) {
                if (matchesCorePackage(profile, platform.packageId, platform.architecture)) {
                    matching.add(platform);
                }
            }
            return Collections.unmodifiableList(matching);
        }
        return filterPlatformsByPublishedBoardName(platforms, boardName);
    }

    /** Dynamic board lookup that does not require a hard-coded profile entry. */
    public static List<ArduinoPlatformCatalog.PlatformVersion> filterPlatformsByPublishedBoardName(
            List<ArduinoPlatformCatalog.PlatformVersion> platforms, String boardName) {
        if (platforms == null || boardName == null || boardName.trim().isEmpty()) {
            return platforms == null ? Collections.<ArduinoPlatformCatalog.PlatformVersion>emptyList() : platforms;
        }
        String wanted = normalize(boardName);
        List<ArduinoPlatformCatalog.PlatformVersion> matching = new java.util.ArrayList<>();
        for (ArduinoPlatformCatalog.PlatformVersion platform : platforms) {
            for (String publishedBoard : platform.boards) {
                if (wanted.equals(normalize(publishedBoard))) {
                    matching.add(platform);
                    break;
                }
            }
        }
        return Collections.unmodifiableList(matching.isEmpty() ? platforms : matching);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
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

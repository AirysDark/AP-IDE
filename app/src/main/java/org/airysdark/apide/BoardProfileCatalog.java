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
            new Profile("Arduino Uno R4", "renesas", "arduino:renesas_uno", "USB / serial; board variant dependent"),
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

    public static Profile find(String displayName) {
        if (displayName != null) {
            for (Profile profile : PROFILES) {
                if (profile.displayName.equals(displayName)) return profile;
            }
        }
        return PROFILES.get(0);
    }
}

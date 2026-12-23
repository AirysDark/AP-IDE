package org.airysdark.apide;

import org.junit.Test;
import static org.junit.Assert.*;

public class BoardProfileCatalogTest {
    @Test
    public void mapsClassicUnoToAvrCore() {
        BoardProfileCatalog.Profile profile = BoardProfileCatalog.find("Arduino Uno");
        assertEquals("avr", profile.architecture);
        assertEquals("arduino:avr", profile.corePackage);
    }

    @Test
    public void mapsUnoR4ToRenesasCoreRatherThanClassicAvr() {
        BoardProfileCatalog.Profile profile = BoardProfileCatalog.find("Arduino Uno R4");
        assertEquals("renesas_uno", profile.architecture);
        assertEquals("arduino:renesas_uno", profile.corePackage);
    }

    @Test
    public void mapsEsp32AndEsp8266ToDifferentPackages() {
        assertEquals("esp32:esp32", BoardProfileCatalog.find("ESP32").corePackage);
        assertEquals("esp8266:esp8266", BoardProfileCatalog.find("ESP8266").corePackage);
    }

    @Test
    public void unknownBoardFallsBackToNotSelected() {
        assertEquals("Not selected", BoardProfileCatalog.find("unsupported").displayName);
        assertEquals("", BoardProfileCatalog.find("unsupported").corePackage);
    }
}

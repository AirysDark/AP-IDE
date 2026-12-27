package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import static org.junit.Assert.*;

public class ArduinoDependencyReadinessTest {
    private static final String HASH = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String SOURCE = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private static final class Fixture {
        final File base;
        final ArduinoCoreInventory coreInventory;
        final ArduinoLibraryInventory libraryInventory;
        final ArduinoBuildManifest manifest;

        Fixture() throws Exception {
            base = Files.createTempDirectory("apide-dependency-readiness").toFile();
            File coreRoot = new File(base, "cores");
            File core = new File(coreRoot, "avr-1.8.6");
            assertTrue(core.mkdirs());
            Files.write(new File(core, "platform.txt").toPath(),
                    "name=Arduino AVR\n".getBytes(StandardCharsets.UTF_8));
            coreInventory = new ArduinoCoreInventory(coreRoot, new File(base, "cores.properties"));
            coreInventory.registerValidated("arduino:avr", "1.8.6", "avr",
                    Collections.singletonList("uno"), core, HASH);

            File libraryRoot = new File(base, "libraries");
            File library = new File(libraryRoot, "Example");
            File src = new File(library, "src");
            assertTrue(src.mkdirs());
            Files.write(new File(src, "Example.cpp").toPath(), "void example() {}\n".getBytes(StandardCharsets.UTF_8));
            libraryInventory = new ArduinoLibraryInventory(libraryRoot, new File(base, "libraries.properties"));
            CustomArduinoLibraryValidator.Report validation = CustomArduinoLibraryValidator.validate(library);
            libraryInventory.registerValidated("Example", "1.2.3", library, HASH, validation);

            Map<String, String> pins = new LinkedHashMap<>();
            pins.put("Example", "1.2.3");
            manifest = ArduinoBuildManifest.create(SOURCE, "uno", "arduino:avr", "1.8.6", "avr", pins);
        }
    }

    @Test public void exactEnabledCoreAndLibraryPinsAreSatisfied() throws Exception {
        Fixture f = new Fixture();
        ArduinoDependencyReadiness result = ArduinoDependencyReadiness.evaluate(
                f.manifest, f.coreInventory.list(), f.libraryInventory.list(), null, null);
        assertTrue(result.satisfied);
        assertTrue(result.blockers.isEmpty());
    }

    @Test public void missingExactLibraryVersionIsBlocked() throws Exception {
        Fixture f = new Fixture();
        Map<String, String> pins = new LinkedHashMap<>();
        pins.put("Example", "9.9.9");
        ArduinoBuildManifest manifest = ArduinoBuildManifest.create(SOURCE, "uno",
                "arduino:avr", "1.8.6", "avr", pins);
        ArduinoDependencyReadiness result = ArduinoDependencyReadiness.evaluate(
                manifest, f.coreInventory.list(), f.libraryInventory.list(), null, null);
        assertFalse(result.satisfied);
        assertTrue(result.format().contains("Example@9.9.9"));
    }

    @Test public void disabledCoreAndLibraryAreBlocked() throws Exception {
        Fixture f = new Fixture();
        f.coreInventory.setEnabled("arduino:avr", "1.8.6", false);
        f.libraryInventory.setEnabled("Example", "1.2.3", false);
        ArduinoDependencyReadiness result = ArduinoDependencyReadiness.evaluate(
                f.manifest, f.coreInventory.list(), f.libraryInventory.list(), null, null);
        assertFalse(result.satisfied);
        assertTrue(result.format().contains("disabled"));
    }

    @Test public void inventoryReadErrorsAreBlockers() throws Exception {
        Fixture f = new Fixture();
        ArduinoDependencyReadiness result = ArduinoDependencyReadiness.evaluate(
                f.manifest, null, null, "corrupt core inventory", "corrupt library inventory");
        assertFalse(result.satisfied);
        assertTrue(result.format().contains("corrupt core inventory"));
        assertTrue(result.format().contains("corrupt library inventory"));
    }

    @Test public void invalidManifestCannotPassDependencyCheck() {
        ArduinoDependencyReadiness result = ArduinoDependencyReadiness.evaluate(
                null, Collections.<ArduinoCoreInventory.Entry>emptyList(),
                Collections.<ArduinoLibraryInventory.Entry>emptyList(), null, null);
        assertFalse(result.satisfied);
        assertTrue(result.format().contains("valid build manifest"));
    }
}

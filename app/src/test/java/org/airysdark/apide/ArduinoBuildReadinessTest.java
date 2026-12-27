package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import static org.junit.Assert.*;

public class ArduinoBuildReadinessTest {
    private static final String HASH = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    private ArduinoCoreInventory inventory(File base) throws Exception {
        File root = new File(base, "cores");
        File core = new File(root, "avr-1.8.6");
        assertTrue(core.mkdirs());
        Files.write(new File(core, "platform.txt").toPath(), "name=Arduino AVR\n".getBytes(StandardCharsets.UTF_8));
        ArduinoCoreInventory inventory = new ArduinoCoreInventory(root, new File(base, "inventory.properties"));
        inventory.registerValidated("arduino:avr", "1.8.6", "avr", Collections.singletonList("uno"), core, HASH);
        return inventory;
    }

    @Test public void requiresAnExactSelectedCore() throws Exception {
        ArduinoBuildReadiness.Report report = ArduinoBuildReadiness.evaluate("", "", "", Collections.emptyList(), null);
        assertEquals(ArduinoBuildReadiness.State.NO_SELECTION, report.state);
        assertFalse(report.canCompile());
        assertTrue(report.format().contains("Select a board core version"));
    }

    @Test public void rejectsMissingOrDisabledCore() throws Exception {
        File base = Files.createTempDirectory("apide-readiness").toFile();
        ArduinoCoreInventory inventory = inventory(base);
        assertEquals(ArduinoBuildReadiness.State.CORE_MISSING,
                ArduinoBuildReadiness.evaluate("arduino:avr", "2.0.0", "avr", inventory.list(), null).state);
        inventory.setEnabled("arduino:avr", "1.8.6", false);
        assertEquals(ArduinoBuildReadiness.State.CORE_DISABLED,
                ArduinoBuildReadiness.evaluate("arduino:avr", "1.8.6", "avr", inventory.list(), null).state);
    }

    @Test public void enabledCoreStillRequiresAndroidToolchain() throws Exception {
        File base = Files.createTempDirectory("apide-readiness-toolchain").toFile();
        ArduinoBuildReadiness.Report report = ArduinoBuildReadiness.evaluate(
                "arduino:avr", "1.8.6", "avr", inventory(base).list(), null);
        assertEquals(ArduinoBuildReadiness.State.TOOLCHAIN_MISSING, report.state);
        assertFalse(report.canCompile());
        assertTrue(report.format().contains("Android-native compiler/toolchain"));
    }

    @Test public void projectPinnedCoreMustExistAsAnExactInstalledVersion() throws Exception {
        File base = Files.createTempDirectory("apide-pinned-core").toFile();
        ArduinoCoreInventory inventory = inventory(base);

        ArduinoBuildReadiness.Report report = ArduinoBuildReadiness.evaluate(
                "arduino:avr:uno", "arduino:avr", "2.0.0", "avr", inventory.list(), null);
        assertEquals(ArduinoBuildReadiness.State.CORE_MISSING, report.state);
        assertTrue(report.format().contains("Install the selected platform core"));
        assertFalse(report.canCompile());
    }

    @Test public void projectBoardMustBeSelectedAndSupportedByInstalledCore() throws Exception {
        File base = Files.createTempDirectory("apide-board-readiness").toFile();
        ArduinoCoreInventory inventory = inventory(base);

        ArduinoBuildReadiness.Report missingBoard = ArduinoBuildReadiness.evaluate(
                "", "arduino:avr", "1.8.6", "avr", inventory.list(), null);
        assertEquals(ArduinoBuildReadiness.State.BOARD_NOT_SELECTED, missingBoard.state);
        assertTrue(missingBoard.format().contains("board ID"));

        ArduinoBuildReadiness.Report matchingBoard = ArduinoBuildReadiness.evaluate(
                "arduino:avr:uno", "arduino:avr", "1.8.6", "avr", inventory.list(), null);
        assertEquals(ArduinoBuildReadiness.State.TOOLCHAIN_MISSING, matchingBoard.state);
        assertTrue(matchingBoard.format().contains("Android-native compiler/toolchain"));

        ArduinoBuildReadiness.Report mismatchedBoard = ArduinoBuildReadiness.evaluate(
                "arduino:avr:mega", "arduino:avr", "1.8.6", "avr", inventory.list(), null);
        assertEquals(ArduinoBuildReadiness.State.CORE_BOARD_MISMATCH, mismatchedBoard.state);
        assertTrue(mismatchedBoard.format().contains("not listed as supported"));
        assertFalse(mismatchedBoard.canCompile());
    }

    @Test public void reportsUnreadableInventoryWithoutPretendingReady() {
        ArduinoBuildReadiness.Report report = ArduinoBuildReadiness.evaluate(
                "arduino:avr", "1.8.6", "avr", null, "registry checksum mismatch");
        assertEquals(ArduinoBuildReadiness.State.INVENTORY_ERROR, report.state);
        assertFalse(report.canCompile());
        assertTrue(report.format().contains("registry checksum mismatch"));
    }
}
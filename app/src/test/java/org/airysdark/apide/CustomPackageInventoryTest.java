package org.airysdark.apide;

import org.json.JSONException;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.*;

public class CustomPackageInventoryTest {
    @Test
    public void recordsValidatedPackageAndReturnsImmutableSnapshot() throws Exception {
        File staged = Files.createTempDirectory("apide-inventory-").toFile();
        try {
            CustomPackageInventory inventory = new CustomPackageInventory();
            CustomPackageInventory.Entry entry = inventory.recordValidated(manifest("1.0.0"), staged);
            assertEquals(CustomPackageInventory.State.VALIDATED, entry.state);
            assertEquals("org.airysdark.apide.test-package", entry.packageId);
            assertEquals(1, inventory.snapshot().size());
            try {
                inventory.snapshot().clear();
                fail("Snapshot must be immutable");
            } catch (UnsupportedOperationException expected) {
                assertNotNull(expected);
            }
        } finally { deleteTree(staged); }
    }

    @Test
    public void activationDisablesPreviousVersionAndAllowsRollback() throws Exception {
        File first = Files.createTempDirectory("apide-inventory-v1-").toFile();
        File second = Files.createTempDirectory("apide-inventory-v2-").toFile();
        try {
            CustomPackageInventory inventory = new CustomPackageInventory();
            inventory.recordValidated(manifest("1.0.0"), first);
            inventory.recordValidated(manifest("2.0.0"), second);

            assertEquals(CustomPackageInventory.State.ACTIVE,
                    inventory.activate("org.airysdark.apide.test-package", "1.0.0").state);
            assertEquals(CustomPackageInventory.State.DISABLED,
                    inventory.activate("org.airysdark.apide.test-package", "2.0.0")
                            .state == CustomPackageInventory.State.ACTIVE
                            ? inventory.get("org.airysdark.apide.test-package", "1.0.0").state
                            : null);
            assertEquals(CustomPackageInventory.State.ACTIVE,
                    inventory.get("org.airysdark.apide.test-package", "2.0.0").state);

            inventory.activate("org.airysdark.apide.test-package", "1.0.0");
            assertEquals(CustomPackageInventory.State.ACTIVE,
                    inventory.get("org.airysdark.apide.test-package", "1.0.0").state);
            assertEquals(CustomPackageInventory.State.DISABLED,
                    inventory.get("org.airysdark.apide.test-package", "2.0.0").state);
        } finally {
            deleteTree(first);
            deleteTree(second);
        }
    }

    @Test
    public void refusesDuplicateVersionAndMissingStagingDirectory() throws Exception {
        File staged = Files.createTempDirectory("apide-inventory-duplicate-").toFile();
        File missing = new File(staged, "missing");
        try {
            CustomPackageInventory inventory = new CustomPackageInventory();
            inventory.recordValidated(manifest("1.0.0"), staged);
            try {
                inventory.recordValidated(manifest("1.0.0"), staged);
                fail("Duplicate version should be rejected");
            } catch (IllegalStateException expected) { assertNotNull(expected.getMessage()); }
            try {
                inventory.recordValidated(manifest("2.0.0"), missing);
                fail("Missing staging directory should be rejected");
            } catch (IllegalArgumentException expected) { assertNotNull(expected.getMessage()); }
        } finally { deleteTree(staged); }
    }

    @Test
    public void activeVersionMustBeDisabledBeforeRemoval() throws Exception {
        File staged = Files.createTempDirectory("apide-inventory-remove-").toFile();
        try {
            CustomPackageInventory inventory = new CustomPackageInventory();
            inventory.recordValidated(manifest("1.0.0"), staged);
            inventory.activate("org.airysdark.apide.test-package", "1.0.0");
            try {
                inventory.remove("org.airysdark.apide.test-package", "1.0.0");
                fail("Active package must not be removed");
            } catch (IllegalStateException expected) { assertNotNull(expected.getMessage()); }
            inventory.disable("org.airysdark.apide.test-package", "1.0.0");
            inventory.remove("org.airysdark.apide.test-package", "1.0.0");
            assertTrue(inventory.snapshot().isEmpty());
        } finally { deleteTree(staged); }
    }

    private CustomBoardPackageManifest manifest(String version) throws JSONException {
        String json = "{"
                + "\"schemaVersion\":1,"
                + "\"packageId\":\"org.airysdark.apide.test-package\","
                + "\"displayName\":\"Test package\","
                + "\"version\":\"" + version + "\","
                + "\"packageType\":\"ap-ide-board-support\","
                + "\"targets\":[{\"boardId\":\"keyestudio-max\",\"features\":[\"display\"]}],"
                + "\"artifacts\":[{\"id\":\"test-library\",\"kind\":\"arduino-library-archive\","
                + "\"url\":\"https://packages.example.org/test.zip\",\"sha256\":\""
                + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"sizeBytes\":1}],"
                + "\"minimumApIdeVersion\":\"0.1.0\",\"license\":\"MIT\"}";
        return CustomBoardPackageManifest.parse(json);
    }

    private void deleteTree(File file) throws IOException {
        if (!file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        Files.deleteIfExists(file.toPath());
    }
}

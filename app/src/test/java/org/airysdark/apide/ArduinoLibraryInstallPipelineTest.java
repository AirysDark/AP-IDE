package org.airysdark.apide;

import org.junit.Test;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

public class ArduinoLibraryInstallPipelineTest {
    @Test public void installsValidatedLibraryAndRemovesItSafely() throws Exception {
        File base = Files.createTempDirectory("apide-library-pipeline").toFile();
        File archive = new File(base, "test.zip");
        byte[] bytes = zip("Example/src/Example.cpp", "void setup() {}");
        Files.write(archive.toPath(), bytes);
        String hash = sha256(bytes);
        CustomBoardPackageManifest.Artifact artifact =
                CustomBoardPackageManifest.Artifact.forArduinoLibrary(
                        "example-1.0.0", "https://example.org/example.zip", hash, bytes.length);
        File root = new File(base, "libraries");
        File staging = new File(base, "staging");
        File inventoryFile = new File(base, "inventory.properties");

        ArduinoLibraryInstallPipeline.Result result =
                ArduinoLibraryInstallPipeline.installVerifiedArchive("Example", "1.0.0", archive,
                        artifact, staging, root, inventoryFile);
        assertTrue(new File(result.installedDirectory, "src/Example.cpp").isFile());
        assertEquals(1, ArduinoLibraryInstallPipeline.listInstalled(root, inventoryFile).size());
        ArduinoLibraryInstallPipeline.remove(root, inventoryFile, "Example", "1.0.0");
        assertTrue(ArduinoLibraryInstallPipeline.listInstalled(root, inventoryFile).isEmpty());
        assertFalse(result.installedDirectory.exists());
        deleteTree(base);
    }

    @Test public void refusesToOverwriteInstalledVersion() throws Exception {
        File base = Files.createTempDirectory("apide-library-no-overwrite").toFile();
        byte[] bytes = zip("src/Example.cpp", "void setup() {}");
        File archive = new File(base, "test.zip");
        Files.write(archive.toPath(), bytes);
        CustomBoardPackageManifest.Artifact artifact =
                CustomBoardPackageManifest.Artifact.forArduinoLibrary(
                        "example-1.0.0", "https://example.org/example.zip", sha256(bytes), bytes.length);
        File root = new File(base, "libraries");
        File staging = new File(base, "staging");
        File inventory = new File(base, "inventory.properties");
        ArduinoLibraryInstallPipeline.installVerifiedArchive("Example", "1.0.0", archive, artifact, staging, root, inventory);
        try {
            ArduinoLibraryInstallPipeline.installVerifiedArchive("Example", "1.0.0", archive, artifact, staging, root, inventory);
            fail("Expected duplicate installation to be rejected");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("already installed"));
        }
        assertEquals(1, ArduinoLibraryInstallPipeline.listInstalled(root, inventory).size());
        deleteTree(base);
    }

    private static byte[] zip(String path, String content) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(path));
            zip.write(content.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }
    private static String sha256(byte[] bytes) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder result = new StringBuilder();
        for (byte b : hash) result.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return result.toString();
    }
    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}

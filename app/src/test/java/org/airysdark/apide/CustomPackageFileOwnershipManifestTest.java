package org.airysdark.apide;

import org.json.JSONException;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class CustomPackageFileOwnershipManifestTest {
    @Test
    public void parsesOwnershipRecordsAndResolvesInsideRoot() throws Exception {
        File root = Files.createTempDirectory("apide-owned-root-").toFile();
        try {
            CustomPackageFileOwnershipManifest manifest = parse("src/Example.cpp", 12,
                    "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
            CustomPackageFileOwnershipManifest.OwnedFile owned = manifest.files.get(0);
            assertEquals("org.airysdark.apide.max", manifest.packageId);
            assertEquals("1.0.0", manifest.version);
            assertEquals(12, owned.sizeBytes);
            assertEquals(new File(root, "src/Example.cpp").getCanonicalPath(),
                    manifest.resolveOwnedFile(root, owned).getPath());
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsTraversalAbsoluteBackslashAndDuplicatePaths() throws Exception {
        assertInvalid("../outside.cpp", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        assertInvalid("/etc/hosts", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        assertInvalid("src\\\\..\\\\outside.cpp", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        String hash = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        String json = "{\"packageId\":\"org.airysdark.apide.max\",\"version\":\"1.0.0\",\"files\":["
                + file("src/A.h", 1, hash) + "," + file("src/a.h", 1, hash) + "]}";
        try { CustomPackageFileOwnershipManifest.parse(json); fail("Case-colliding paths must fail"); }
        catch (JSONException expected) { assertNotNull(expected.getMessage()); }
    }

    @Test
    public void rejectsBadDigestAndOversizedFile() throws Exception {
        assertInvalid("src/A.h", "not-a-digest");
        String json = "{\"packageId\":\"org.airysdark.apide.max\",\"version\":\"1.0.0\",\"files\":["
                + file("src/A.h", 999999999L,
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa") + "]}";
        try { CustomPackageFileOwnershipManifest.parse(json); fail("Oversized file must fail"); }
        catch (JSONException expected) { assertNotNull(expected.getMessage()); }
    }

    @Test
    public void rejectsManifestOwnedPathThatResolvesOutsideRoot() throws Exception {
        File parent = Files.createTempDirectory("apide-owned-symlink-").toFile();
        File root = new File(parent, "root");
        assertTrue(root.mkdir());
        File outside = new File(parent, "outside");
        assertTrue(outside.mkdir());
        try {
            File link = new File(root, "linked");
            try {
                Files.createSymbolicLink(link.toPath(), outside.toPath());
            } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
                return;
            }
            CustomPackageFileOwnershipManifest manifest = parse("linked/secret.txt", 1,
                    "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
            try {
                manifest.resolveOwnedFile(root, manifest.files.get(0));
                fail("Canonical path must not escape root");
            } catch (IOException expected) { assertNotNull(expected.getMessage()); }
        } finally { deleteTree(parent); }
    }

    private CustomPackageFileOwnershipManifest parse(String path, long size, String digest) throws JSONException {
        return CustomPackageFileOwnershipManifest.parse("{\"packageId\":\"org.airysdark.apide.max\","
                + "\"version\":\"1.0.0\",\"files\":[" + file(path, size, digest) + "]}");
    }

    private String file(String path, long size, String digest) {
        String escaped = path.replace("\\\\", "\\\\\\\\").replace("\"", "\\\"");
        return "{\"path\":\"" + escaped + "\",\"sizeBytes\":" + size + ",\"sha256\":\"" + digest + "\"}";
    }

    private void assertInvalid(String path, String digest) throws Exception {
        try { parse(path, 1, digest); fail("Invalid ownership entry must fail: " + path); }
        catch (JSONException expected) { assertNotNull(expected.getMessage()); }
    }

    private void deleteTree(File file) throws IOException {
        if (!file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        Files.deleteIfExists(file.toPath());
    }
}

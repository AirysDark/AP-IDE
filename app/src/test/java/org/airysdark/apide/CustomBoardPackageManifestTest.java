package org.airysdark.apide;

import org.json.JSONException;
import org.junit.Test;

import static org.junit.Assert.*;

public class CustomBoardPackageManifestTest {
    private static final String HASH = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private String manifest(String url, String hash, long size) {
        return "{"
                + "\"schemaVersion\":1,"
                + "\"packageId\":\"org.airysdark.apide.max-support\","
                + "\"displayName\":\"Keyestudio MAX support\","
                + "\"version\":\"1.2.3\","
                + "\"packageType\":\"ap-ide-board-support\","
                + "\"targets\":[{\"boardId\":\"keyestudio-max\",\"features\":[\"display\",\"touch\",\"sd-storage\"]}],"
                + "\"artifacts\":[{\"id\":\"max-display-lib\",\"kind\":\"arduino-library-archive\","
                + "\"url\":\"" + url + "\",\"sha256\":\"" + hash + "\",\"sizeBytes\":" + size + "}],"
                + "\"minimumApIdeVersion\":\"0.1.0\","
                + "\"license\":\"MIT\""
                + "}";
    }

    @Test
    public void acceptsValidManifestAndNormalizesDigest() throws Exception {
        CustomBoardPackageManifest parsed = CustomBoardPackageManifest.parse(
                manifest("https://packages.example.org/max.zip", HASH.toUpperCase(), 1024));
        assertEquals("org.airysdark.apide.max-support", parsed.packageId);
        assertEquals("keyestudio-max", parsed.targets.get(0).boardId);
        assertEquals(3, parsed.targets.get(0).features.size());
        assertEquals(HASH, parsed.artifacts.get(0).sha256);
        assertEquals(1024L, parsed.artifacts.get(0).sizeBytes);
    }

    @Test
    public void rejectsUnknownSchema() {
        expectInvalid(manifest("https://packages.example.org/max.zip", HASH, 1024)
                .replace("\"schemaVersion\":1", "\"schemaVersion\":2"));
    }

    @Test
    public void rejectsHttpArtifactUrl() {
        expectInvalid(manifest("http://packages.example.org/max.zip", HASH, 1024));
    }

    @Test
    public void rejectsUrlCredentials() {
        expectInvalid(manifest("https://user:pass@packages.example.org/max.zip", HASH, 1024));
    }

    @Test
    public void rejectsMalformedSha256() {
        expectInvalid(manifest("https://packages.example.org/max.zip", "abc", 1024));
    }

    @Test
    public void rejectsEmptyOrOversizedArtifact() {
        expectInvalid(manifest("https://packages.example.org/max.zip", HASH, 0));
        expectInvalid(manifest("https://packages.example.org/max.zip", HASH,
                CustomBoardPackageManifest.MAX_ARTIFACT_BYTES + 1));
    }

    @Test
    public void rejectsDuplicateArtifactIds() {
        String one = "\"id\":\"max-display-lib\",\"kind\":\"arduino-library-archive\","
                + "\"url\":\"https://packages.example.org/max.zip\",\"sha256\":\"" + HASH + "\",\"sizeBytes\":1024";
        String two = "\"id\":\"max-display-lib\",\"kind\":\"arduino-library-archive\","
                + "\"url\":\"https://packages.example.org/touch.zip\",\"sha256\":\"" + HASH + "\",\"sizeBytes\":1024";
        String base = manifest("https://packages.example.org/max.zip", HASH, 1024);
        String duplicated = base.replace("\"artifacts\":[{" + one + "}]", "\"artifacts\":[{" + one + "},{" + two + "}]");
        expectInvalid(duplicated);
    }

    @Test
    public void rejectsMalformedJsonAndOversizedManifest() {
        expectInvalid("{not-json");
        expectInvalid(new String(new char[1024 * 1024 + 1]).replace('\0', 'x'));
    }

    private void expectInvalid(String input) {
        try {
            CustomBoardPackageManifest.parse(input);
            fail("Expected manifest to be rejected");
        } catch (JSONException expected) {
            assertNotNull(expected.getMessage());
        }
    }
}

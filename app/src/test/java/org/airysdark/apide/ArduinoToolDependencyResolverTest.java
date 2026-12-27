package org.airysdark.apide;

import org.json.JSONException;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.*;

public class ArduinoToolDependencyResolverTest {
    private static final String PLATFORM_INDEX =
            "{\"packages\":[{\"name\":\"arduino\",\"platforms\":[{"
            + "\"name\":\"AVR\",\"version\":\"1.0\",\"architecture\":\"avr\","
            + "\"toolsDependencies\":[{\"packager\":\"arduino\",\"name\":\"avr-gcc\",\"version\":\"7.3\"}]}]}]}";

    private static String toolIndex(String host, String url, String checksum) {
        return "{\"packages\":[{\"name\":\"arduino\",\"tools\":[{"
                + "\"name\":\"avr-gcc\",\"version\":\"7.3\",\"systems\":[{"
                + "\"host\":\"" + host + "\",\"url\":\"" + url + "\","
                + "\"checksum\":\"" + checksum + "\",\"size\":1234,"
                + "\"archiveFileName\":\"tool.tar.bz2\"}]}]}]}";
    }

    private ArduinoPlatformCatalog.PlatformVersion platform() throws Exception {
        return ArduinoPlatformCatalog.parse(Collections.singletonList(PLATFORM_INDEX)).get(0);
    }

    @Test
    public void resolvesExactDependencyAndHost() throws Exception {
        String index = toolIndex("x86_64-pc-linux-gnu", "https://example.test/tool.tar.bz2",
                "SHA-256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        ArduinoToolDependencyResolver.Resolution result = ArduinoToolDependencyResolver.resolve(
                platform(), Collections.singletonList(index), "x86_64-pc-linux-gnu");
        assertEquals(1, result.resolved.size());
        assertTrue(result.unresolved.isEmpty());
        assertTrue(result.isComplete());
    }

    @Test
    public void doesNotGuessHostAliasesOrVersions() throws Exception {
        String index = toolIndex("x86_64-pc-linux-gnu", "https://example.test/tool.tar.bz2",
                "SHA-256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        ArduinoToolDependencyResolver.Resolution result = ArduinoToolDependencyResolver.resolve(
                platform(), Collections.singletonList(index), "aarch64-linux-android");
        assertTrue(result.resolved.isEmpty());
        assertEquals(1, result.unresolved.size());
        assertFalse(result.isComplete());
    }

    @Test
    public void rejectsInsecureOrIncompleteArtifactMetadata() throws Exception {
        String index = toolIndex("x86_64-pc-linux-gnu", "http://example.test/tool.tar.bz2", "missing");
        ArduinoToolDependencyResolver.Resolution result = ArduinoToolDependencyResolver.resolve(
                platform(), Collections.singletonList(index), "x86_64-pc-linux-gnu");
        assertEquals(1, result.resolved.size());
        assertFalse(result.isComplete());
    }

    @Test
    public void rejectsAmbiguousExactHostToolEntries() throws Exception {
        String first = toolIndex("android-arm64-v8a", "https://example.test/tool-a.tar.bz2",
                "SHA-256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        String second = toolIndex("android-arm64-v8a", "https://example.test/tool-b.tar.bz2",
                "SHA-256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb");
        ArduinoToolDependencyResolver.Resolution result = ArduinoToolDependencyResolver.resolve(
                platform(), java.util.Arrays.asList(first, second), "android-arm64-v8a");
        assertTrue(result.resolved.isEmpty());
        assertEquals(1, result.unresolved.size());
        assertTrue(result.unresolved.get(0).contains("ambiguous matching entries: 2"));
        assertFalse(result.isComplete());
    }

    @Test
    public void rejectsCredentialedAndFragmentedHttpsUrls() throws Exception {
        String credentialed = toolIndex("x86_64-pc-linux-gnu",
                "https://user:pass@example.test/tool.tar.bz2",
                "SHA-256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        ArduinoToolDependencyResolver.Resolution first = ArduinoToolDependencyResolver.resolve(
                platform(), Collections.singletonList(credentialed), "x86_64-pc-linux-gnu");
        assertFalse(first.isComplete());

        String fragmented = toolIndex("x86_64-pc-linux-gnu", "https://example.test/tool.tar.bz2#payload",
                "SHA-256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        ArduinoToolDependencyResolver.Resolution second = ArduinoToolDependencyResolver.resolve(
                platform(), Collections.singletonList(fragmented), "x86_64-pc-linux-gnu");
        assertFalse(second.isComplete());
    }

    @Test(expected = JSONException.class)
    public void rejectsMalformedIndexWithoutPackages() throws Exception {
        ArduinoToolDependencyResolver.resolve(platform(),
                Collections.singletonList("{\"bad\":[]}"), "x86_64-pc-linux-gnu");
    }
}

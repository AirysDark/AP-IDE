package org.airysdark.apide;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class ArduinoPlatformRecipeTest {
    @Test public void parsesCommentsAndProperties() {
        ArduinoPlatformRecipe.Result result = ArduinoPlatformRecipe.parse("# comment\ncompiler.path = /opt/toolchain\nrecipe.cpp.o.pattern={cmd}");
        assertTrue(result.valid);
        assertEquals("/opt/toolchain", result.properties.get("compiler.path"));
        assertEquals("Parsed 2 platform properties.", result.message);
    }

    @Test public void rejectsMalformedAndDuplicateProperties() {
        assertFalse(ArduinoPlatformRecipe.parse("missing-separator").valid);
        assertFalse(ArduinoPlatformRecipe.parse("x=1\nx=2").valid);
        assertFalse(ArduinoPlatformRecipe.parse("bad key=value").valid);
    }

    @Test public void resolvesNestedVariables() throws Exception {
        ArduinoPlatformRecipe.Result result = ArduinoPlatformRecipe.parse("root=/tools\ncompiler=${root}/gcc\nrecipe=${compiler} -c ${source}");
        assertTrue(result.valid);
        assertEquals("/tools/gcc -c Main.cpp",
                ArduinoPlatformRecipe.resolve(result.properties.get("recipe"),
                        withSource(result.properties, "source", "Main.cpp")));
    }

    @Test public void rejectsMissingAndCircularVariables() throws Exception {
        ArduinoPlatformRecipe.Result missing = ArduinoPlatformRecipe.parse("recipe=${notFound}");
        try { ArduinoPlatformRecipe.resolve(missing.properties.get("recipe"), missing.properties); fail(); }
        catch (ArduinoPlatformRecipe.ResolutionException expected) { assertTrue(expected.getMessage().contains("Unresolved")); }

        ArduinoPlatformRecipe.Result circular = ArduinoPlatformRecipe.parse("a=${b}\nb=${a}");
        try { ArduinoPlatformRecipe.resolve(circular.properties.get("a"), circular.properties); fail(); }
        catch (ArduinoPlatformRecipe.ResolutionException expected) { assertTrue(expected.getMessage().contains("Circular")); }
    }

    @Test public void tokenizesQuotedPathsWithoutShellEvaluation() throws Exception {
        assertEquals(Arrays.asList("/tools/my compiler", "-DNAME=hello world", "&&", "echo", "unsafe"),
                ArduinoPlatformRecipe.tokenize("\"/tools/my compiler\" -DNAME='hello world' && echo unsafe"));
    }

    @Test public void rejectsUnmatchedQuotesAndTrailingEscape() throws Exception {
        try { ArduinoPlatformRecipe.tokenize("compiler \"unterminated"); fail(); }
        catch (ArduinoPlatformRecipe.ResolutionException expected) { assertTrue(expected.getMessage().contains("quote")); }
        try { ArduinoPlatformRecipe.tokenize("compiler " + (char) 92); fail(); }
        catch (ArduinoPlatformRecipe.ResolutionException expected) { assertTrue(expected.getMessage().contains("escape")); }
    }

    private static java.util.Map<String, String> withSource(java.util.Map<String, String> original,
            String key, String value) {
        java.util.Map<String, String> copy = new java.util.LinkedHashMap<>(original);
        copy.put(key, value);
        return copy;
    }
}

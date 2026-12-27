package org.airysdark.apide;

import org.junit.Test;
import static org.junit.Assert.*;

public class IntelHexParserTest {
    @Test public void parsesAndPadsSinglePage() {
        IntelHexParser.Image image = IntelHexParser.parse(
                ":0400000001020304F2\n:00000001FF\n");
        assertEquals(1, image.pages.size());
        assertEquals(0, image.pages.get(0).address);
        assertArrayEquals(new byte[] {1,2,3,4}, java.util.Arrays.copyOf(image.pages.get(0).data, 4));
        assertEquals((byte) 0xFF, image.pages.get(0).data[4]);
    }

    @Test public void fillsGapsBetweenDataRecords() {
        IntelHexParser.Image image = IntelHexParser.parse(
                ":0100000001FE\n:01008000027D\n:00000001FF\n");
        assertEquals(2, image.pages.size());
        assertEquals(0xFF, image.pages.get(0).data[127] & 255);
        assertEquals(2, image.pages.get(1).data[0] & 255);
    }

    @Test public void supportsExtendedLinearAddress() {
        IntelHexParser.Image image = IntelHexParser.parse(
                ":020000040001F9\n:0100000001FE\n:00000001FF\n");
        assertEquals(65536, image.lowestAddress);
    }

    @Test public void rejectsBadChecksum() {
        try {
            IntelHexParser.parse(":0400000001020304F3\n:00000001FF\n");
            fail("Expected checksum failure");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("checksum"));
        }
    }

    @Test public void requiresEofAndRejectsOverlappingRecords() {
        try {
            IntelHexParser.parse(":0100000001FE\n");
            fail("Expected EOF failure");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("EOF"));
        }
        try {
            IntelHexParser.parse(":0100000001FE\n:0100000001FE\n:00000001FF\n");
            fail("Expected overlap failure");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("overlapping"));
        }
    }
}

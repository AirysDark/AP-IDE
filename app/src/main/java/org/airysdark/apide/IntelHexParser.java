package org.airysdark.apide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Strict Intel HEX reader for AVR flash images. Addresses are byte addresses. */
public final class IntelHexParser {
    private static final int MAX_IMAGE_BYTES = 1024 * 1024;

    public static final class Page {
        public final int address;
        public final byte[] data;
        private Page(int address, byte[] data) {
            this.address = address;
            this.data = data.clone();
        }
    }

    public static final class Image {
        public final List<Page> pages;
        public final int lowestAddress;
        public final int highestAddressExclusive;
        private Image(List<Page> pages, int low, int high) {
            this.pages = Collections.unmodifiableList(new ArrayList<>(pages));
            this.lowestAddress = low;
            this.highestAddressExclusive = high;
        }
    }

    private IntelHexParser() {}

    public static Image parse(String hex) {
        return parse(hex, 128);
    }

    /** Parses records, validates checksums and returns contiguous, 0xFF-padded pages. */
    public static Image parse(String hex, int pageSize) {
        if (hex == null) throw new IllegalArgumentException("Intel HEX input is required.");
        if (pageSize <= 0 || pageSize > 4096 || (pageSize & (pageSize - 1)) != 0) {
            throw new IllegalArgumentException("Page size must be a power of two between 1 and 4096.");
        }
        Map<Integer, Byte> bytes = new TreeMap<>();
        long upperAddress = 0;
        boolean eof = false;
        int lineNumber = 0;
        for (String raw : hex.split("\\r?\\n", -1)) {
            lineNumber++;
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (eof) throw error(lineNumber, "content after EOF record");
            if (!line.startsWith(":") || (line.length() & 1) != 1) {
                throw error(lineNumber, "malformed record");
            }
            int count = parseByte(line, 1, lineNumber);
            int expectedLength = 1 + 2 * (count + 5);
            if (line.length() != expectedLength) throw error(lineNumber, "record length mismatch");
            int address = (parseByte(line, 3, lineNumber) << 8) | parseByte(line, 5, lineNumber);
            int type = parseByte(line, 7, lineNumber);
            int sum = count + (address >>> 8) + (address & 255) + type;
            byte[] record = new byte[count];
            for (int i = 0; i < count; i++) {
                int value = parseByte(line, 9 + i * 2, lineNumber);
                record[i] = (byte) value;
                sum += value;
            }
            int checksum = parseByte(line, 9 + count * 2, lineNumber);
            if (((sum + checksum) & 255) != 0) throw error(lineNumber, "checksum mismatch");
            switch (type) {
                case 0x00:
                    long absolute = upperAddress + address;
                    if (absolute + count > MAX_IMAGE_BYTES) throw error(lineNumber, "address exceeds 1 MiB safety limit");
                    for (int i = 0; i < count; i++) {
                        int at = (int) absolute + i;
                        if (bytes.putIfAbsent(at, record[i]) != null) throw error(lineNumber, "overlapping data records");
                    }
                    break;
                case 0x01:
                    if (count != 0 || address != 0) throw error(lineNumber, "invalid EOF record");
                    eof = true;
                    break;
                case 0x02:
                    if (count != 2 || address != 0) throw error(lineNumber, "invalid extended segment address");
                    upperAddress = (((record[0] & 255) << 8) | (record[1] & 255)) << 4;
                    break;
                case 0x04:
                    if (count != 2 || address != 0) throw error(lineNumber, "invalid extended linear address");
                    upperAddress = (long) (((record[0] & 255) << 8) | (record[1] & 255)) << 16;
                    break;
                case 0x03:
                case 0x05:
                    if (count != 4 || address != 0) throw error(lineNumber, "invalid start-address record");
                    break;
                default:
                    throw error(lineNumber, "unsupported record type " + type);
            }
        }
        if (!eof) throw new IllegalArgumentException("Intel HEX is missing its EOF record.");
        if (bytes.isEmpty()) throw new IllegalArgumentException("Intel HEX contains no flash data.");
        int low = bytes.keySet().iterator().next();
        int high = ((TreeMap<Integer, Byte>) bytes).lastKey() + 1;
        int firstPage = (low / pageSize) * pageSize;
        int lastPage = ((high - 1) / pageSize) * pageSize;
        List<Page> pages = new ArrayList<>();
        for (int base = firstPage; base <= lastPage; base += pageSize) {
            byte[] page = new byte[pageSize];
            java.util.Arrays.fill(page, (byte) 0xFF);
            for (int i = 0; i < pageSize; i++) {
                Byte value = bytes.get(base + i);
                if (value != null) page[i] = value;
            }
            pages.add(new Page(base, page));
        }
        return new Image(pages, low, high);
    }

    private static int parseByte(String line, int offset, int lineNumber) {
        try {
            return Integer.parseInt(line.substring(offset, offset + 2), 16);
        } catch (RuntimeException e) {
            throw error(lineNumber, "invalid hexadecimal byte");
        }
    }

    private static IllegalArgumentException error(int line, String message) {
        return new IllegalArgumentException("Intel HEX line " + line + ": " + message + ".");
    }
}

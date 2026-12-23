package org.airysdark.apide;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

public class CustomPackageArchiveInspectorTest {
    @Test
    public void acceptsSmallSafeArchive() throws Exception {
        File zip = makeZip("library/src/library.cpp", "void setup() {}");
        try {
            CustomPackageArchiveInspector.Report report = CustomPackageArchiveInspector.inspect(zip);
            assertEquals(1, report.entryCount);
            assertEquals(1, report.fileCount);
            assertTrue(report.paths.contains("library/src/library.cpp"));
        } finally {
            assertTrue(zip.delete());
        }
    }

    @Test
    public void rejectsParentTraversal() throws Exception {
        File zip = makeZip("../outside.txt", "no");
        try { expectInvalid(zip); } finally { assertTrue(zip.delete()); }
    }

    @Test
    public void rejectsAbsolutePaths() throws Exception {
        File zip = makeZip("/outside.txt", "no");
        try { expectInvalid(zip); } finally { assertTrue(zip.delete()); }
    }

    @Test
    public void rejectsBackslashPaths() throws Exception {
        File zip = makeZip("..\\outside.txt", "no");
        try { expectInvalid(zip); } finally { assertTrue(zip.delete()); }
    }

    @Test
    public void rejectsFileUsedAsParentDirectory() throws Exception {
        File zip = makeZipWithTwo("library", "file", "library/src/main.cpp", "source");
        try { expectInvalid(zip); } finally { assertTrue(zip.delete()); }
    }

    @Test
    public void rejectsUnixSymlinkFromCentralDirectoryMetadata() throws Exception {
        File zip = makeZip("library/link", "target");
        try {
            markFirstEntryAsUnixSymlink(zip);
            expectInvalid(zip);
        } finally {
            assertTrue(zip.delete());
        }
    }

    @Test
    public void rejectsCentralDirectoryEntryCountMismatch() throws Exception {
        File zip = makeZip("library/src/library.cpp", "source");
        try {
            corruptEocdEntryCount(zip);
            expectInvalid(zip);
        } finally {
            assertTrue(zip.delete());
        }
    }

    @Test
    public void rejectsEmptyArchive() throws Exception {
        File zip = File.createTempFile("apide-empty-", ".zip");
        try (ZipOutputStream ignored = new ZipOutputStream(new FileOutputStream(zip))) {
            // Deliberately empty archive.
        }
        try { expectInvalid(zip); } finally { assertTrue(zip.delete()); }
    }

    private File makeZip(String name, String body) throws IOException {
        File file = File.createTempFile("apide-package-", ".zip");
        try (ZipOutputStream output = new ZipOutputStream(new FileOutputStream(file))) {
            output.putNextEntry(new ZipEntry(name));
            output.write(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            output.closeEntry();
        }
        return file;
    }

    private File makeZipWithTwo(String firstName, String firstBody, String secondName, String secondBody)
            throws IOException {
        File file = File.createTempFile("apide-package-", ".zip");
        try (ZipOutputStream output = new ZipOutputStream(new FileOutputStream(file))) {
            output.putNextEntry(new ZipEntry(firstName));
            output.write(firstBody.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            output.closeEntry();
            output.putNextEntry(new ZipEntry(secondName));
            output.write(secondBody.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            output.closeEntry();
        }
        return file;
    }

    private void corruptEocdEntryCount(File zip) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(zip, "rw")) {
            long length = file.length();
            long eocd = -1;
            for (long pos = Math.max(0, length - 65557); pos <= length - 22; pos++) {
                file.seek(pos);
                if (readU32(file) == 0x06054b50L) {
                    long commentLengthPosition = pos + 20;
                    file.seek(commentLengthPosition);
                    int commentLength = file.read() | (file.read() << 8);
                    if (pos + 22L + commentLength == length) {
                        eocd = pos;
                        break;
                    }
                }
            }
            if (eocd < 0) throw new IOException("ZIP EOCD not found in test archive.");
            file.seek(eocd + 10);
            file.write(2); // total entries, low byte
            file.write(0); // total entries, high byte
        }
    }

    private void markFirstEntryAsUnixSymlink(File zip) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(zip, "rw")) {
            long length = file.length();
            long central = -1;
            for (long pos = 0; pos <= length - 46; pos++) {
                file.seek(pos);
                if (readU32(file) == 0x02014b50L) { central = pos; break; }
            }
            if (central < 0) throw new IOException("Central directory not found in test ZIP.");
            file.seek(central + 4);
            file.write(20); // version made by low byte
            file.write(3);  // Unix host OS in high byte
            file.seek(central + 38);
            writeU32(file, ((long) 0120777) << 16);
        }
    }

    private long readU32(RandomAccessFile file) throws IOException {
        long a = file.read();
        long b = file.read();
        long c = file.read();
        long d = file.read();
        if ((a | b | c | d) < 0) throw new IOException("Unexpected end of test ZIP.");
        return a | (b << 8) | (c << 16) | (d << 24);
    }

    private void writeU32(RandomAccessFile file, long value) throws IOException {
        file.write((int) value & 0xff);
        file.write((int) (value >>> 8) & 0xff);
        file.write((int) (value >>> 16) & 0xff);
        file.write((int) (value >>> 24) & 0xff);
    }

    private void expectInvalid(File file) throws IOException {
        try {
            CustomPackageArchiveInspector.inspect(file);
            fail("Expected archive to be rejected");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
    }
}

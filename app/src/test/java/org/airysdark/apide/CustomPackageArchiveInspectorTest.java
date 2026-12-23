package org.airysdark.apide;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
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
        try {
            expectInvalid(zip);
        } finally {
            assertTrue(zip.delete());
        }
    }

    @Test
    public void rejectsAbsolutePaths() throws Exception {
        File zip = makeZip("/outside.txt", "no");
        try {
            expectInvalid(zip);
        } finally {
            assertTrue(zip.delete());
        }
    }

    @Test
    public void rejectsBackslashPaths() throws Exception {
        File zip = makeZip("..\\outside.txt", "no");
        try {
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
        try {
            expectInvalid(zip);
        } finally {
            assertTrue(zip.delete());
        }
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

    private void expectInvalid(File file) throws IOException {
        try {
            CustomPackageArchiveInspector.inspect(file);
            fail("Expected archive to be rejected");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
    }
}

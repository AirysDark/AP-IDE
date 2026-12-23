package org.airysdark.apide;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class CustomArduinoLibraryValidatorTest {
    @Test
    public void acceptsConventionalSrcLayout() throws Exception {
        File root = freshDirectory();
        try {
            File src = new File(root, "src");
            assertTrue(src.mkdir());
            write(new File(src, "Example.cpp"), "void setup() {}");
            write(new File(src, "Example.h"), "#pragma once");
            CustomArduinoLibraryValidator.Report report = CustomArduinoLibraryValidator.validate(root);
            assertEquals(root.getCanonicalFile(), report.libraryRoot);
            assertEquals(2, report.fileCount);
            assertTrue(report.usesSrcLayout);
            assertFalse(report.hasLibraryProperties);
        } finally { deleteTree(root); }
    }

    @Test
    public void findsLibraryInsideSingleRepositoryWrapper() throws Exception {
        File root = freshDirectory();
        try {
            File wrapper = new File(root, "library-main");
            File src = new File(wrapper, "src");
            assertTrue(src.mkdirs());
            write(new File(wrapper, "library.properties"), "name=Example");
            write(new File(src, "Example.cpp"), "void setup() {}");
            CustomArduinoLibraryValidator.Report report = CustomArduinoLibraryValidator.validate(root);
            assertEquals(wrapper.getCanonicalFile(), report.libraryRoot);
            assertTrue(report.hasLibraryProperties);
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsArchiveWithoutRecognizableLibraryRoot() throws Exception {
        File root = freshDirectory();
        try {
            write(new File(root, "README.md"), "not a library");
            expectInvalid(root);
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsLibraryWithoutSourceOrHeaderFiles() throws Exception {
        File root = freshDirectory();
        try {
            assertTrue(new File(root, "src").mkdir());
            write(new File(root, "README.md"), "no source");
            expectInvalid(root);
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsMultiplePossibleLibraryRoots() throws Exception {
        File root = freshDirectory();
        try {
            for (String name : new String[]{"one", "two"}) {
                File src = new File(new File(root, name), "src");
                assertTrue(src.mkdirs());
                write(new File(src, "Example.cpp"), "void setup() {}");
            }
            expectInvalid(root);
        } finally { deleteTree(root); }
    }

    @Test
    public void rejectsSymbolicLinksWhenSupported() throws Exception {
        File root = freshDirectory();
        File outside = freshDirectory();
        try {
            assertTrue(new File(root, "src").mkdir());
            write(new File(root, "src/Example.cpp"), "void setup() {}");
            File link = new File(root, "linked");
            try {
                Files.createSymbolicLink(link.toPath(), outside.toPath());
            } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
                return; // Symlink creation is not supported in this test environment.
            }
            expectInvalid(root);
        } finally {
            deleteTree(root);
            deleteTree(outside);
        }
    }

    @Test
    public void rejectsSymbolicLinkUsedAsLibraryWrapperWhenSupported() throws Exception {
        File root = freshDirectory();
        File outside = freshDirectory();
        try {
            File src = new File(outside, "src");
            assertTrue(src.mkdir());
            write(new File(src, "Example.cpp"), "void setup() {}");
            File link = new File(root, "library-wrapper");
            try {
                Files.createSymbolicLink(link.toPath(), outside.toPath());
            } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
                return; // Symlink creation is not supported in this test environment.
            }
            expectInvalid(root);
        } finally {
            deleteTree(root);
            deleteTree(outside);
        }
    }

    private void expectInvalid(File root) throws IOException {
        try {
            CustomArduinoLibraryValidator.validate(root);
            fail("Expected invalid library layout to be rejected");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    private File freshDirectory() throws IOException {
        File file = File.createTempFile("apide-library-layout-", ".tmp");
        if (!file.delete() || !file.mkdir()) throw new IOException("Cannot create test directory.");
        return file;
    }

    private void write(File file, String value) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create test parent.");
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(value.getBytes(StandardCharsets.UTF_8));
        }
    }

    private void deleteTree(File file) {
        if (Files.isSymbolicLink(file.toPath())) {
            file.delete();
            return;
        }
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}

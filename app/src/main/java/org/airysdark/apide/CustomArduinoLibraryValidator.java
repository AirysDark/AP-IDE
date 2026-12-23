package org.airysdark.apide;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.nio.file.Files;

/**
 * Read-only structural validation for an extracted Arduino library.
 * This does not compile, activate, or execute any package content.
 */
public final class CustomArduinoLibraryValidator {
    private static final int MAX_FILES = CustomPackageArchiveInspector.MAX_ENTRIES;
    private static final int MAX_DEPTH = 32;

    private CustomArduinoLibraryValidator() { }

    public static final class Report {
        public final File libraryRoot;
        public final int fileCount;
        public final boolean hasLibraryProperties;
        public final boolean usesSrcLayout;

        private Report(File libraryRoot, int fileCount, boolean hasLibraryProperties, boolean usesSrcLayout) {
            this.libraryRoot = libraryRoot;
            this.fileCount = fileCount;
            this.hasLibraryProperties = hasLibraryProperties;
            this.usesSrcLayout = usesSrcLayout;
        }
    }

    /**
     * Accepts a library root or an archive wrapper containing exactly one library root.
     * A valid candidate must contain compilable C/C++ source/header files and either a
     * library.properties file or a conventional src directory.
     */
    public static Report validate(File extractedDirectory) throws IOException {
        if (extractedDirectory == null || !extractedDirectory.isDirectory()) {
            throw new IOException("Extracted library directory is missing.");
        }
        if (Files.isSymbolicLink(extractedDirectory.toPath())) {
            throw new IOException("Extracted library root must not be a symbolic link.");
        }
        File base = extractedDirectory.getCanonicalFile();
        List<File> candidates = new ArrayList<>();
        if (isLibraryCandidate(base)) candidates.add(base);

        File[] children = base.listFiles();
        if (children == null) throw new IOException("Cannot read extracted library directory.");
        for (File child : children) {
            // Do not follow a wrapper symlink while discovering candidate roots.
            if (Files.isSymbolicLink(child.toPath())) {
                throw new IOException("Extracted library contains a symbolic link.");
            }
            if (!child.isDirectory()) continue;
            File canonicalChild = child.getCanonicalFile();
            String basePrefix = base.getPath() + File.separator;
            if (!canonicalChild.getPath().startsWith(basePrefix)) {
                throw new IOException("Library candidate escapes the extraction directory.");
            }
            if (isLibraryCandidate(canonicalChild)) {
                candidates.add(canonicalChild);
            }
        }
        if (candidates.isEmpty()) {
            throw new IOException("Archive does not contain a recognizable Arduino library root.");
        }
        if (candidates.size() != 1) {
            throw new IOException("Archive contains multiple possible Arduino library roots.");
        }

        File root = candidates.get(0);
        int[] count = new int[]{0};
        boolean[] code = new boolean[]{false};
        scan(root, root, 0, count, code);
        if (!code[0]) throw new IOException("Arduino library has no C/C++ source or header files.");
        File properties = new File(root, "library.properties");
        File src = new File(root, "src");
        return new Report(root, count[0], properties.isFile(), src.isDirectory());
    }

    private static boolean isLibraryCandidate(File root) {
        if (!root.isDirectory()) return false;
        File properties = new File(root, "library.properties");
        File src = new File(root, "src");
        return properties.isFile() || src.isDirectory();
    }

    private static void scan(File root, File current, int depth, int[] count, boolean[] code)
            throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("Library directory nesting is too deep.");
        File[] children = current.listFiles();
        if (children == null) throw new IOException("Cannot read library directory.");
        for (File child : children) {
            if (Files.isSymbolicLink(child.toPath())) {
                throw new IOException("Library contains a symbolic link.");
            }
            File canonical = child.getCanonicalFile();
            String prefix = root.getPath() + File.separator;
            if (!canonical.getPath().startsWith(prefix)) {
                throw new IOException("Library contains a path that escapes its root.");
            }
            if (child.isDirectory()) {
                scan(root, child, depth + 1, count, code);
            } else if (child.isFile()) {
                if (++count[0] > MAX_FILES) throw new IOException("Library contains too many files.");
                String name = child.getName().toLowerCase(java.util.Locale.ROOT);
                if (name.endsWith(".h") || name.endsWith(".hh") || name.endsWith(".hpp")
                        || name.endsWith(".hxx") || name.endsWith(".c") || name.endsWith(".cc")
                        || name.endsWith(".cpp") || name.endsWith(".cxx")) {
                    code[0] = true;
                }
            } else {
                throw new IOException("Library contains an unsupported filesystem entry.");
            }
        }
    }
}

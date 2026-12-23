package org.airysdark.apide;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Conservative first-install activator for explicitly mapped package files.
 *
 * Existing destination files are never overwritten. The caller must provide an explicit mapping
 * from validated staging files to install-relative paths. No archive content is executed.
 */
public final class CustomPackageActivationCoordinator {
    public static final class InstallFile {
        public final File source;
        public final String destinationRelativePath;

        public InstallFile(File source, String destinationRelativePath) {
            if (source == null || destinationRelativePath == null) {
                throw new IllegalArgumentException("Source file and destination path are required.");
            }
            this.source = source;
            this.destinationRelativePath = destinationRelativePath;
        }
    }

    public static final class ActivatedFile {
        public final String relativePath;
        public final long sizeBytes;
        public final String sha256;

        private ActivatedFile(String relativePath, long sizeBytes, String sha256) {
            this.relativePath = relativePath;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256;
        }
    }

    public static final class Result {
        public final List<ActivatedFile> files;

        private Result(List<ActivatedFile> files) {
            this.files = Collections.unmodifiableList(new ArrayList<>(files));
        }
    }

    private CustomPackageActivationCoordinator() { }

    public static Result activate(List<InstallFile> plan, CustomPackageInstallJournal journal)
            throws IOException {
        return activateInternal(plan, journal, null);
    }

    /**
     * Activates files, writes a durable ownership manifest, and only then commits the journal.
     * The manifest must live outside both staging and the installed package tree.
     */
    public static Result activateWithOwnershipManifest(List<InstallFile> plan,
            CustomPackageInstallJournal journal, File manifestFile) throws IOException {
        if (manifestFile == null) throw new IllegalArgumentException("Ownership manifest path is required.");
        return activateInternal(plan, journal, manifestFile);
    }

    private static Result activateInternal(List<InstallFile> plan, CustomPackageInstallJournal journal,
            File manifestFile) throws IOException {
        if (plan == null || plan.isEmpty() || journal == null) {
            throw new IllegalArgumentException("A non-empty install plan and transaction journal are required.");
        }
        CustomPackageInstallJournal.Transaction tx = journal.read();
        if (tx == null || tx.stage != CustomPackageInstallJournal.Stage.EXTRACTED) {
            throw new IOException("Journal must be EXTRACTED before activation.");
        }
        File stagingRoot = new File(tx.stagingPath).getCanonicalFile();
        File destinationRoot = new File(tx.destinationPath).getCanonicalFile();
        if (stagingRoot.equals(destinationRoot)
                || stagingRoot.toPath().startsWith(destinationRoot.toPath())
                || destinationRoot.toPath().startsWith(stagingRoot.toPath())) {
            throw new IOException("Staging and installation destination must not overlap.");
        }
        if (!stagingRoot.isDirectory()) throw new IOException("Transaction staging directory is missing.");
        if (destinationRoot.exists() && !destinationRoot.isDirectory()) {
            throw new IOException("Installation destination is not a directory.");
        }

        List<Prepared> prepared = new ArrayList<>();
        Set<String> destinations = new HashSet<>();
        long total = 0;
        for (InstallFile item : plan) {
            if (item == null) throw new IOException("Install plan contains a missing entry.");
            validateRelativePath(item.destinationRelativePath);
            String folded = item.destinationRelativePath.toLowerCase(Locale.ROOT);
            if (!destinations.add(folded)) throw new IOException("Install plan has duplicate or case-colliding paths.");
            File source = item.source.getCanonicalFile();
            if (!source.toPath().startsWith(stagingRoot.toPath())
                    || source.equals(stagingRoot) || !source.isFile()
                    || Files.isSymbolicLink(item.source.toPath())) {
                throw new IOException("Install source must be a regular file inside transaction staging.");
            }
            long size = source.length();
            if (size > CustomPackageArchiveInspector.MAX_ENTRY_BYTES
                    || total > CustomPackageArchiveInspector.MAX_EXPANDED_BYTES - size) {
                throw new IOException("Install plan exceeds the permitted file or total size.");
            }
            total += size;
            File target = new File(destinationRoot, item.destinationRelativePath);
            File parent = target.getParentFile();
            if (parent == null) throw new IOException("Install target has no parent directory.");
            assertNoSymlinkComponents(destinationRoot, item.destinationRelativePath);
            if (target.exists() || Files.isSymbolicLink(target.toPath())) {
                throw new IOException("Refusing to overwrite a pre-existing destination: "
                        + item.destinationRelativePath);
            }
            prepared.add(new Prepared(source, target, item.destinationRelativePath, size, hash(source)));
        }

        File canonicalManifest = null;
        if (manifestFile != null) {
            canonicalManifest = manifestFile.getAbsoluteFile();
            File manifestParent = canonicalManifest.getParentFile();
            if (manifestParent == null || !manifestParent.isDirectory()) {
                throw new IOException("Ownership manifest parent directory must already exist.");
            }
            File canonicalParent = manifestParent.getCanonicalFile();
            canonicalManifest = new File(canonicalParent, canonicalManifest.getName());
            if (canonicalManifest.toPath().startsWith(destinationRoot.toPath())
                    || canonicalManifest.toPath().startsWith(stagingRoot.toPath())
                    || destinationRoot.toPath().startsWith(canonicalManifest.toPath())
                    || stagingRoot.toPath().startsWith(canonicalManifest.toPath())) {
                throw new IOException("Ownership manifest must be outside staging and installed package trees.");
            }
            if (!tx.packageId.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,159}")
                    || !tx.version.matches("[A-Za-z0-9][A-Za-z0-9.+_-]{0,159}")) {
                throw new IOException("Transaction package identity cannot be represented in an ownership manifest.");
            }
            if (canonicalManifest.exists() || Files.isSymbolicLink(canonicalManifest.toPath())) {
                throw new IOException("Ownership manifest already exists; refusing to replace it.");
            }
        }

        List<File> createdFiles = new ArrayList<>();
        List<File> createdDirectories = new ArrayList<>();
        boolean manifestWritten = false;
        try {
            if (!destinationRoot.exists()) {
                if (!destinationRoot.mkdirs()) throw new IOException("Cannot create installation destination.");
                createdDirectories.add(destinationRoot);
            }
            journal.advance(CustomPackageInstallJournal.Stage.ACTIVATION_STARTED);
            for (Prepared item : prepared) {
                createParents(destinationRoot, item.target.getParentFile(), createdDirectories);
                if (item.target.exists() || Files.isSymbolicLink(item.target.toPath())) {
                    throw new IOException("Install target appeared during activation: " + item.relativePath);
                }
                File temporary = File.createTempFile(".apide-install-", ".tmp", item.target.getParentFile());
                boolean moved = false;
                try {
                    Files.copy(item.source.toPath(), temporary.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    if (temporary.length() != item.size || !item.sha256.equals(hash(temporary))) {
                        throw new IOException("Staged file changed while being installed: " + item.relativePath);
                    }
                    try {
                        Files.move(temporary.toPath(), item.target.toPath(), StandardCopyOption.ATOMIC_MOVE);
                    } catch (AtomicMoveNotSupportedException unsupported) {
                        Files.move(temporary.toPath(), item.target.toPath());
                    }
                    moved = true;
                    createdFiles.add(item.target);
                } finally {
                    if (!moved) Files.deleteIfExists(temporary.toPath());
                }
            }
            for (Prepared item : prepared) {
                if (!item.target.isFile() || item.target.length() != item.size
                        || !item.sha256.equals(hash(item.target))) {
                    throw new IOException("Installed file verification failed: " + item.relativePath);
                }
            }
            List<ActivatedFile> activated = new ArrayList<>();
            for (Prepared item : prepared) {
                activated.add(new ActivatedFile(item.relativePath, item.size, item.sha256));
            }
            if (canonicalManifest != null) {
                CustomPackageOwnershipManifestStore.writeNew(canonicalManifest, tx.packageId, tx.version, activated);
                manifestWritten = true;
            }
            journal.advance(CustomPackageInstallJournal.Stage.COMMITTED);
            return new Result(activated);
        } catch (IOException | RuntimeException failure) {
            if (manifestWritten && canonicalManifest != null) {
                try { Files.deleteIfExists(canonicalManifest.toPath()); }
                catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            }
            for (int i = createdFiles.size() - 1; i >= 0; i--) {
                try { Files.deleteIfExists(createdFiles.get(i).toPath()); }
                catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            }
            for (int i = createdDirectories.size() - 1; i >= 0; i--) {
                File directory = createdDirectories.get(i);
                try {
                    String[] children = directory.list();
                    if (children != null && children.length == 0) Files.deleteIfExists(directory.toPath());
                } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            }
            try {
                CustomPackageInstallJournal.Transaction current = journal.read();
                if (current != null && current.stage != CustomPackageInstallJournal.Stage.COMMITTED
                        && current.stage != CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED) {
                    journal.advance(CustomPackageInstallJournal.Stage.ROLLBACK_REQUIRED);
                }
            } catch (IOException | RuntimeException journalFailure) {
                failure.addSuppressed(journalFailure);
            }
            throw failure;
        }
    }

    private static void validateRelativePath(String path) throws IOException {
        if (path.isEmpty() || path.length() > 1024 || path.startsWith("/")
                || path.indexOf('\\') >= 0 || path.indexOf(':') >= 0 || path.indexOf('\0') >= 0) {
            throw new IOException("Install destination path is absolute or malformed.");
        }
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw new IOException("Install destination path contains an unsafe segment.");
            }
        }
    }

    private static void assertNoSymlinkComponents(File root, String relative) throws IOException {
        File cursor = root;
        for (String segment : relative.split("/")) {
            cursor = new File(cursor, segment);
            if (Files.isSymbolicLink(cursor.toPath())) {
                throw new IOException("Install destination contains a symbolic link.");
            }
        }
    }

    private static void createParents(File root, File parent, List<File> created) throws IOException {
        if (parent.equals(root)) return;
        if (!parent.getCanonicalFile().toPath().startsWith(root.getCanonicalFile().toPath())) {
            throw new IOException("Install parent escapes destination.");
        }
        if (parent.exists()) {
            if (!parent.isDirectory() || Files.isSymbolicLink(parent.toPath())) {
                throw new IOException("Install parent is not a safe directory.");
            }
            return;
        }
        createParents(root, parent.getParentFile(), created);
        if (!parent.mkdir()) {
            if (!parent.isDirectory()) throw new IOException("Cannot create install directory.");
        } else {
            created.add(parent);
        }
    }

    private static String hash(File file) throws IOException {
        final MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by Android.", impossible);
        }
        try (java.io.InputStream input = Files.newInputStream(file.toPath())) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder result = new StringBuilder(64);
        for (byte b : digest.digest()) result.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return result.toString();
    }

    private static final class Prepared {
        final File source;
        final File target;
        final String relativePath;
        final long size;
        final String sha256;
        Prepared(File source, File target, String relativePath, long size, String sha256) {
            this.source = source; this.target = target; this.relativePath = relativePath;
            this.size = size; this.sha256 = sha256;
        }
    }
}

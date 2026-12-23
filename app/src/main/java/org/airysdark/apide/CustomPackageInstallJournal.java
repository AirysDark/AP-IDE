package org.airysdark.apide;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/**
 * Durable, single-transaction recovery journal for a future package installer.
 *
 * This class only records transaction intent/state. It never moves package files, executes content,
 * changes permissions, or decides that a transaction is safe to resume automatically.
 */
public final class CustomPackageInstallJournal {
    private static final String FORMAT_VERSION = "1";

    public enum Stage {
        PREPARED,
        STAGED,
        VALIDATED,
        EXTRACTED,
        ACTIVATION_STARTED,
        COMMITTED,
        ROLLBACK_REQUIRED
    }

    public static final class Transaction {
        public final String packageId;
        public final String version;
        public final String stagingPath;
        public final String destinationPath;
        public final Stage stage;

        private Transaction(String packageId, String version, String stagingPath,
                String destinationPath, Stage stage) {
            this.packageId = packageId;
            this.version = version;
            this.stagingPath = stagingPath;
            this.destinationPath = destinationPath;
            this.stage = stage;
        }

        private Transaction withStage(Stage next) {
            return new Transaction(packageId, version, stagingPath, destinationPath, next);
        }
    }

    private final File journalFile;

    public CustomPackageInstallJournal(File journalFile) {
        if (journalFile == null) throw new IllegalArgumentException("Journal file is required.");
        this.journalFile = journalFile;
    }

    public synchronized Transaction begin(String packageId, String version,
            File stagingDirectory, File destinationDirectory) throws IOException {
        validateIdentifier(packageId, "package ID");
        validateIdentifier(version, "version");
        if (stagingDirectory == null || destinationDirectory == null) {
            throw new IllegalArgumentException("Staging and destination directories are required.");
        }
        File safeStaging = validateTransactionPath(stagingDirectory, "staging");
        File safeDestination = validateTransactionPath(destinationDirectory, "destination");
        String stagingPath = safeStaging.getPath();
        String destinationPath = safeDestination.getPath();
        if (pathsOverlap(stagingPath, destinationPath)) {
            throw new IOException("Staging and destination paths must be separate, non-overlapping directories.");
        }
        if (read() != null) {
            throw new IllegalStateException("An install transaction already exists; recover or clear it first.");
        }
        Transaction tx = new Transaction(packageId, version, stagingPath, destinationPath, Stage.PREPARED);
        write(tx);
        return tx;
    }

    public synchronized Transaction advance(Stage next) throws IOException {
        Transaction current = read();
        if (current == null) throw new IllegalStateException("No install transaction exists.");
        if (next == null || !isAllowed(current.stage, next)) {
            throw new IllegalStateException("Invalid install transaction stage transition.");
        }
        Transaction updated = current.withStage(next);
        write(updated);
        return updated;
    }

    public synchronized Transaction read() throws IOException {
        if (!journalFile.exists()) return null;
        Properties properties = new Properties();
        try (FileInputStream input = new FileInputStream(journalFile)) {
            properties.load(input);
        } catch (IllegalArgumentException malformed) {
            throw new IOException("Install journal is malformed.", malformed);
        }
        if (!FORMAT_VERSION.equals(properties.getProperty("formatVersion"))) {
            throw new IOException("Unsupported install journal format.");
        }
        String packageId = properties.getProperty("packageId");
        String version = properties.getProperty("version");
        String staging = properties.getProperty("stagingPath");
        String destination = properties.getProperty("destinationPath");
        String stageText = properties.getProperty("stage");
        validateIdentifier(packageId, "package ID");
        validateIdentifier(version, "version");
        if (staging == null || destination == null || staging.isEmpty() || destination.isEmpty()) {
            throw new IOException("Install journal paths are missing.");
        }
        try {
            return new Transaction(packageId, version, staging, destination, Stage.valueOf(stageText));
        } catch (RuntimeException invalidStage) {
            throw new IOException("Install journal stage is invalid.", invalidStage);
        }
    }

    /** Remove only the journal record, and only after the caller has safely resolved the transaction. */
    public synchronized void clear() throws IOException {
        Files.deleteIfExists(journalFile.toPath());
    }

    private void write(Transaction tx) throws IOException {
        File parent = journalFile.getAbsoluteFile().getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) {
            throw new IOException("Cannot create journal directory.");
        }
        Properties properties = new Properties();
        properties.setProperty("formatVersion", FORMAT_VERSION);
        properties.setProperty("packageId", tx.packageId);
        properties.setProperty("version", tx.version);
        properties.setProperty("stagingPath", tx.stagingPath);
        properties.setProperty("destinationPath", tx.destinationPath);
        properties.setProperty("stage", tx.stage.name());

        File temporary = File.createTempFile("apide-install-", ".tmp", parent);
        boolean moved = false;
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                properties.store(output, "AP-IDE package install recovery journal");
                output.getFD().sync();
            }
            try {
                Files.move(temporary.toPath(), journalFile.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary.toPath(), journalFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } finally {
            if (!moved) Files.deleteIfExists(temporary.toPath());
        }
    }

    private static File validateTransactionPath(File supplied, String label) throws IOException {
        java.nio.file.Path lexical = supplied.getAbsoluteFile().toPath().normalize();
        java.nio.file.Path cursor = lexical.getRoot();
        if (cursor == null) throw new IOException("Install " + label + " path must be absolute.");
        for (java.nio.file.Path segment : lexical) {
            cursor = cursor.resolve(segment);
            if (Files.exists(cursor, java.nio.file.LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(cursor)) {
                throw new IOException("Install " + label + " path contains a symbolic link.");
            }
        }
        File canonical = supplied.getCanonicalFile();
        if (canonical.equals(canonical.getParentFile())) {
            throw new IOException("Install " + label + " path is invalid.");
        }
        return canonical;
    }

    private static boolean pathsOverlap(String first, String second) {
        java.nio.file.Path a = new File(first).toPath().normalize();
        java.nio.file.Path b = new File(second).toPath().normalize();
        return a.equals(b) || a.startsWith(b) || b.startsWith(a);
    }

    private static boolean isAllowed(Stage current, Stage next) {
        if (next == Stage.ROLLBACK_REQUIRED) {
            return current != Stage.COMMITTED && current != Stage.ROLLBACK_REQUIRED;
        }
        switch (current) {
            case PREPARED: return next == Stage.STAGED;
            case STAGED: return next == Stage.VALIDATED;
            case VALIDATED: return next == Stage.EXTRACTED;
            case EXTRACTED: return next == Stage.ACTIVATION_STARTED;
            case ACTIVATION_STARTED: return next == Stage.COMMITTED;
            case COMMITTED:
            case ROLLBACK_REQUIRED:
            default: return false;
        }
    }

    private static void validateIdentifier(String value, String label) throws IOException {
        if (value == null || value.isEmpty() || value.length() > 160) {
            throw new IOException("Install journal " + label + " is invalid.");
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (!(Character.isLetterOrDigit(ch) || ch == '.' || ch == '-' || ch == '_' || ch == '+')) {
                throw new IOException("Install journal " + label + " contains unsupported characters.");
            }
        }
    }
}

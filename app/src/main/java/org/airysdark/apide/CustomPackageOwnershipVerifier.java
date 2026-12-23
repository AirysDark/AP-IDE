package org.airysdark.apide;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Read-only verification of files listed in an ownership manifest.
 * It never changes or deletes files and does not prove that unlisted files are safe to remove.
 */
public final class CustomPackageOwnershipVerifier {
    public static final class Report {
        public final List<String> issues;

        private Report(List<String> issues) {
            this.issues = Collections.unmodifiableList(new ArrayList<>(issues));
        }

        public boolean isValid() {
            return issues.isEmpty();
        }
    }

    private static final int BUFFER_SIZE = 8192;

    private CustomPackageOwnershipVerifier() { }

    public static Report verify(File packageRoot, CustomPackageFileOwnershipManifest manifest)
            throws IOException {
        if (packageRoot == null || manifest == null) {
            throw new IllegalArgumentException("Package root and ownership manifest are required.");
        }
        List<String> issues = new ArrayList<>();
        File root = packageRoot.getCanonicalFile();
        if (!root.isDirectory()) {
            issues.add("Package root is missing or is not a directory.");
            return new Report(issues);
        }

        for (CustomPackageFileOwnershipManifest.OwnedFile owned : manifest.files) {
            // Inspect each path component before canonical resolution, because canonical
            // resolution can follow a symlink and obscure the original unsafe path.
            File cursor = root;
            boolean symlink = false;
            String[] segments = owned.relativePath.split("/");
            for (String segment : segments) {
                cursor = new File(cursor, segment);
                if (java.nio.file.Files.isSymbolicLink(cursor.toPath())) {
                    symlink = true;
                    break;
                }
            }
            if (symlink) {
                issues.add(owned.relativePath + ": symbolic links are not allowed.");
                continue;
            }

            File candidate;
            try {
                candidate = manifest.resolveOwnedFile(root, owned);
            } catch (IOException | IllegalArgumentException unsafe) {
                issues.add(owned.relativePath + ": unsafe path resolution.");
                continue;
            }
            if (!candidate.isFile()) {
                issues.add(owned.relativePath + ": file is missing or is not a regular file.");
                continue;
            }
            if (candidate.length() != owned.sizeBytes) {
                issues.add(owned.relativePath + ": size does not match the ownership manifest.");
                continue;
            }
            if (!owned.sha256.equals(hashFile(candidate))) {
                issues.add(owned.relativePath + ": SHA-256 does not match the ownership manifest.");
            }
        }
        return new Report(issues);
    }

    private static String hashFile(File file) throws IOException {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by Android.", impossible);
        }
        byte[] buffer = new byte[BUFFER_SIZE];
        try (FileInputStream input = new FileInputStream(file)) {
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte value : digest.digest()) hex.append(String.format("%02x", value & 0xff));
        return hex.toString();
    }
}

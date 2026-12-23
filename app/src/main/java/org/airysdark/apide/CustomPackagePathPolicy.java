package org.airysdark.apide;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Preflight policy for package-install paths under AP-IDE's private files directory.
 * This class does not create directories or perform installation operations.
 */
public final class CustomPackagePathPolicy {
    private static final String PACKAGE_DIRECTORY = "custom-packages";
    private static final String STAGING_DIRECTORY = "staging";
    private static final String INSTALLED_DIRECTORY = "installed";

    private CustomPackagePathPolicy() { }

    /**
     * Validates the expected private layout:
     * filesDir/custom-packages/staging and filesDir/custom-packages/installed/<package-version>.
     * The destination must not already exist; updates must use a new version directory.
     */
    public static void validateNewInstall(File appFilesDir, File stagingDirectory,
            File installedRootDirectory, File destinationDirectory) throws IOException {
        if (appFilesDir == null || stagingDirectory == null || installedRootDirectory == null
                || destinationDirectory == null) {
            throw new IllegalArgumentException("All package directory paths are required.");
        }

        File filesRoot = appFilesDir.getCanonicalFile();
        if (!filesRoot.isDirectory() || hasSymlinkComponent(appFilesDir)) {
            throw new IOException("App-private files root must be an existing directory without symlink components.");
        }

        File packageRoot = new File(filesRoot, PACKAGE_DIRECTORY).getCanonicalFile();
        File expectedStaging = new File(packageRoot, STAGING_DIRECTORY).getCanonicalFile();
        File expectedInstalled = new File(packageRoot, INSTALLED_DIRECTORY).getCanonicalFile();
        File actualStaging = stagingDirectory.getCanonicalFile();
        File actualInstalled = installedRootDirectory.getCanonicalFile();
        File actualDestination = destinationDirectory.getCanonicalFile();

        if (!actualStaging.equals(expectedStaging)) {
            throw new IOException("Staging directory must be the app-private custom-packages/staging directory.");
        }
        if (!actualInstalled.equals(expectedInstalled)) {
            throw new IOException("Installed packages must use the app-private custom-packages/installed directory.");
        }
        if (!isStrictChild(actualDestination, actualInstalled)) {
            throw new IOException("Package destination must be a child of the installed packages directory.");
        }
        if (hasSymlinkComponent(new File(filesRoot, PACKAGE_DIRECTORY))
                || hasSymlinkComponent(stagingDirectory)
                || hasSymlinkComponent(installedRootDirectory)
                || hasSymlinkComponent(destinationDirectory)) {
            throw new IOException("Package paths must not contain symbolic links.");
        }
        if (!actualStaging.isDirectory()) {
            throw new IOException("Staging directory must already exist.");
        }
        if (!actualInstalled.isDirectory()) {
            throw new IOException("Installed packages root must already exist.");
        }
        if (actualDestination.exists()) {
            throw new IOException("Destination already exists; refusing to overwrite an installed version.");
        }
    }

    private static boolean isStrictChild(File child, File parent) {
        String prefix = parent.getPath() + File.separator;
        return child.getPath().startsWith(prefix);
    }

    private static boolean hasSymlinkComponent(File path) throws IOException {
        Path absolute = path.getAbsoluteFile().toPath().normalize();
        Path root = absolute.getRoot();
        if (root == null) {
            throw new IOException("Unable to resolve absolute package path.");
        }
        Path cursor = root;
        for (Path part : absolute) {
            cursor = cursor.resolve(part);
            if (Files.isSymbolicLink(cursor)) return true;
        }
        return false;
    }
}

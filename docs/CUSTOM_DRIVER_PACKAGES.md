# Custom board driver and support-package design

This document defines the safe package-management boundary for AP-IDE. The metadata parser, bounded artifact downloader, read-only ZIP inspector, and isolated staging extractor are implemented. Extraction re-verifies artifact size and SHA-256, runs ZIP preflight inspection, writes only into a newly created staging child, enforces actual streamed per-file and total expanded-byte limits, refuses overwrites, and removes the staging tree after failures. The read-only `CustomArduinoLibraryValidator` now checks for a recognizable library root, source/header files, conventional `src` layout or `library.properties`, excessive nesting/file count, ambiguous multiple roots, and filesystem symlinks. Candidate discovery rejects top-level symlinked wrapper directories before canonical-path resolution, with a regression test for a wrapper pointing outside the extraction root. The extractor also exposes a combined extract-and-validate operation that deletes the staged directory if layout validation fails. `CustomPackageInventory` now provides an in-memory state model for validated, active, and disabled package versions; switching active versions disables the previous version so it can be reselected for rollback, and active versions must be disabled before inventory removal. This is metadata/state modelling only: it does not move files, persist state, activate code, or execute package content. `CustomPackageInstallJournal` now persists one in-flight transaction in an app-managed properties file using temporary-file writes, `fsync`, and atomic replacement when supported. It records package/version, canonical staging and destination paths, and explicit PREPARED → STAGED → VALIDATED → ACTIVATION_STARTED → COMMITTED stages, with a ROLLBACK_REQUIRED state for interrupted/failed work. Invalid stage jumps and overlapping transactions are rejected. The journal is metadata only: it does not move files or automatically resume/rollback a transaction. `CustomPackageFileOwnershipManifest` now parses a bounded, read-only ownership manifest with package/version identity, relative file paths, per-file size and SHA-256, duplicate/case-collision rejection, and canonical-path containment checks. It describes which files belong to a package version. `CustomPackageOwnershipVerifier` now reads each listed file and checks that it is a regular non-symlink file beneath the package root, matches the declared byte count, and matches its SHA-256 digest. It returns an immutable list of discrepancies and does not modify or delete files. Verification covers only listed files; it does not establish that unlisted files are safe to remove, persist the manifest, or protect against filesystem changes between verification and a later operation. `CustomPackagePathPolicy` now preflights the expected app-private `custom-packages/staging` and `custom-packages/installed/<version>` layout, rejects symbolic-link path components, requires staging and installed roots to exist, and refuses to overwrite an existing version destination. This is a preflight helper only: it does not create directories, move files, coordinate with the journal, or close filesystem race windows between checking and later operations. The transactional installer/recovery coordinator and installation UI remain future work.

## Package categories

AP-IDE must keep these package types separate:

- **Arduino platform/core** — compiler tools, platform recipes, board definitions, and upload tools from an Arduino Boards Manager index.
- **Arduino library** — source/header files and metadata made available to sketches during compilation.
- **AP-IDE board support package** — AP-IDE metadata and optional compatible library bundles for a board such as the Keyestudio MAX, including display, touch, or storage support.
- **Android device/kernel driver** — a system-level driver or kernel module. This is not an Arduino library or board package and must never be installed by the ordinary board-package installer.

A Keyestudio MAX support entry should identify the exact board and any display controller, touch controller, storage interface, and USB/serial interface that the package supports. A package must not claim to add kernel support that the Android device's kernel and vendor image do not already provide.

## Proposed manifest

A future package source should publish a JSON manifest similar to this example:

```json
{
  "schemaVersion": 1,
  "packageId": "org.airysdark.apide.keyestudio-max-support",
  "displayName": "Keyestudio MAX board support",
  "version": "0.1.0",
  "packageType": "ap-ide-board-support",
  "targets": [
    {
      "boardId": "keyestudio-max",
      "features": ["display", "touch", "sd-storage"]
    }
  ],
  "artifacts": [
    {
      "id": "max-display-library",
      "kind": "arduino-library-archive",
      "url": "https://example.invalid/max-display-library.zip",
      "sha256": "REPLACE_WITH_64_HEX_CHARACTER_SHA256",
      "sizeBytes": 0
    }
  ],
  "minimumApIdeVersion": "0.1.0",
  "license": "SEE_ARTIFACT_LICENSE"
}
```

The example URL, checksum, size, and versions are placeholders and are not installable. Production manifests must use a real maintained source and a real SHA-256 digest.

## Validation and installation requirements

The initial `CustomBoardPackageManifest` parser validates schema version, required metadata, package type, semantic version shape, target and feature identifiers, artifact kinds, HTTPS URLs, SHA-256 format, duplicate artifact IDs, and per-artifact/combined size limits. JUnit tests cover valid manifests, unknown schemas, non-HTTPS URLs, URL credentials, malformed hashes, artifact size boundaries, duplicate artifact IDs, malformed JSON, and oversized manifests. These tests are committed but have not yet been confirmed by a CI run. The parser does not fetch URLs or verify that a digest matches downloaded bytes. `CustomPackageArtifactDownloader` now performs a bounded HTTPS GET into app-private cache staging, refuses redirects, enforces declared and maximum byte counts, computes SHA-256 while streaming, deletes failed partial downloads, and only returns a file after the digest matches. It re-hashes a cached verified file before reusing it. This class does not extract or install archives. `CustomPackageArchiveInspector` performs read-only checks for absolute paths, traversal segments, ambiguous backslashes/drive paths, duplicate normalized paths, entry count, per-entry size, total expanded size, and empty archives. Unit tests cover safe ZIPs, traversal, absolute paths, backslashes, empty archives, file-as-parent conflicts, and a crafted Unix symlink entry. The inspector parses ZIP central-directory metadata directly to detect Unix symbolic-link file types. ZIP64 and multi-disk archives are rejected. The inspector remains read-only; JUnit downloader tests now cover a valid digest, digest mismatch, short and oversized bodies, HTTP errors/redirects, and mismatched content length. Interrupted-stream cleanup is now covered by a simulated stream-failure test. The test suite and Android build still need confirmation from CI.

1. Parse the manifest as untrusted input and reject unknown schema versions, missing required fields, malformed identifiers, invalid URLs, negative or excessive artifact sizes, and malformed SHA-256 values.
2. Enforce HTTPS for remote artifacts unless the user explicitly imports a local file through Android's document picker.
3. Download to app-private staging storage with connection/read timeouts and a strict byte limit; never extract directly into a destination.
4. Verify the complete artifact size and SHA-256 digest before extraction or activation. The extractor independently re-checks both before reading the ZIP. A digest proves consistency with the manifest, not publisher identity; signed metadata or a trusted repository is a later hardening requirement.
5. The read-only ZIP inspector rejects traversal/absolute/ambiguous paths, duplicate normalized paths, file-as-parent conflicts, Unix symlink entries, unsupported ZIP64/multi-disk layouts, excessive entry counts, and excessive declared expansion. The staging extractor re-checks each entry path and applies actual byte limits while writing. It accepts only the declared Arduino-library archive kind, re-hashes the artifact before extraction, and refuses an existing staging destination. `CustomArduinoLibraryValidator` performs read-only structural checks after extraction and rejects ambiguous roots, missing source/header files, excessive nesting/file counts, and symlinks. The combined staging operation removes extracted files if layout validation fails. This is not a compiler or licence audit. Extraction and layout validation are still not installation: target compatibility and licence/source review must occur before any activation.
6. Show the package name, version, target board, requested file destinations, source, and licence before installation. Require explicit user confirmation.
7. Install board-support libraries in an app-managed package directory. Keep a manifest of installed files so update, disable, and removal can be performed without deleting user sketches or unrelated files.
8. Use atomic staging and activation so interrupted installs do not leave a half-installed package active. Preserve the previous version until the new version passes validation.
9. Root mode must not be a shortcut around validation. No package-provided script or manifest field may become a shell command. Any future root-only operation needs a separate, fixed, reviewed operation with a preview and confirmation.
10. Do not install Android kernel modules, write to system partitions, or change device permissions as part of an Arduino board-support package. Treat such a requirement as a separate, device-specific project.

## Keyestudio MAX implementation path

1. Identify the exact MAX board revision and the installed display/touch/storage controllers.
2. Determine whether each requirement is an Arduino library, an Arduino platform/core, an Android USB permission/driver issue, or an actual kernel-driver requirement.
3. Prefer published Arduino libraries and existing board definitions where suitable; record exact versions and licences.
4. Add the package manifest parser and validation tests before enabling downloads.
5. Implement staged download, checksum verification, safe archive inspection, and app-private installation.
6. Add UI for source selection, compatibility details, install/update/remove, and error logs.
7. Test malformed manifests, bad hashes, oversized archives, path traversal, interrupted downloads, rollback, and removal on a physical device.

## Non-goals for the first milestone

- Arbitrary root shell commands.
- Silent installation or elevation.
- Installing kernel modules or modifying Android system partitions.
- Claiming that a display library alone makes an unsupported Android USB or kernel interface work.

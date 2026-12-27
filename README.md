# AP-IDE

AP-IDE is a native Android Arduino IDE project, designed to run on Android phones such as the Samsung Galaxy Note20. Its decision logic is now isolated in the JVM-testable `ArduinoBuildReadiness` evaluator, with tests covering no selection, exact-version mismatch, disabled cores, enabled cores that still lack a toolchain, and unreadable inventory. The evaluator deliberately never reports compilation as available until a real Android-compatible compiler is integrated. The goal is to develop, compile, and eventually upload Arduino sketches directly from Android, with support planned for classic Arduino boards and ESP32 devices.


## End-to-end Android IDE architecture

This section records the target architecture AP-IDE is working toward and labels the current implementation honestly. ArduinoDroid is a reference for the general design pattern, not a source-code dependency; AP-IDE must use its own implementation and reviewed, appropriately licensed upstream components.

### 1. Android UI, storage and toolchain layer

- **Android/Java application layer:** editor and tabs, sketch/file management, board and core selection, Boards Manager URLs, library/core inventory, USB permissions, diagnostics and orchestration.
- **Managed toolchain layer (planned):** install versioned, checksum-validated compiler and uploader packages into app-managed storage. A downloaded archive or registered core metadata is not proof that executable tools are installed.
- **Native execution constraint:** Android app storage, SELinux and executable-memory policies mean desktop Linux binaries cannot simply be copied into a writable directory and assumed runnable. AP-IDE must verify ARM64 ABI, Android/Bionic linkage, dynamic dependencies, executable layout and process-launch behaviour. Packaging native tools in `jniLibs/arm64-v8a` or using JNI is a candidate design, not a universal workaround or an implementation claim. Any extraction/install strategy must be tested on supported Android versions without bypassing platform security controls.
- **Root and non-root:** ordinary editing, document access and supported Android USB host operations should work without root. Root mode is an optional, separately authorized capability; a root status probe does not itself implement privileged USB access or custom driver installation.

### Bundled repository hardware sources

The Android build packages the checked-in `ArduinoHardware/` tree—including `ArduinoHardware/ArduinoHardware/tools/`—as a single compressed APK asset rather than thousands of loose assets. In Manage SDKs / Cores, **Install bundled Arduino hardware and tools** extracts the archive into app-private storage at `files/arduino/hardware-source/`. The installer uses path-traversal checks, staging, an idempotent version marker, a 1,024 MiB total expanded-data limit and a 512 MiB per-file limit so the vendored tools tree is not rejected by the former 64 MiB cap. This makes the repository's files available in app-private storage; it does not prove that every executable file is populated, runnable on Android, or compatible with the current device ABI. CI and device checks must verify packaging, extraction, executable presence and runtime compatibility before the tools can be considered usable.

### 2. Sketch preprocessing and build pipeline

The intended build pipeline is a sequence of platform-defined stages, not a single hard-coded AVR command:

1. **Snapshot source and settings:** capture open sketch tabs, selected FQBN/board, exact core and library pins, and stable source identity.
2. **Preprocess `.ino` tabs:** join tabs in deterministic order, normalize line endings/BOM, include `Arduino.h` when needed, and generate safe forward declarations for supported function forms. The current prototype scanner is deliberately limited and is not a complete C++ parser.
3. **Compile core, sketch and libraries:** invoke the selected platform's compiler with resolved board properties, variant headers, include paths and flags. AVR examples use `avr-gcc`/`avr-g++`; ESP32 and other architectures use their own toolchains.
4. **Archive and link where required:** run the platform's declared archive/link recipes (for AVR, this commonly includes `avr-ar` and `avr-gcc`) and produce the platform's expected executable output.
5. **Convert firmware where required:** for AVR, `avr-objcopy` commonly converts ELF output to Intel HEX. Other platforms may produce different artifact formats.
6. **Validate outputs and report diagnostics:** require successful stage exit codes and expected non-empty artifacts; preserve bounded logs and actionable errors.

**Current boundary:** AP-IDE has source snapshot/preprocessing groundwork, platform recipe planning, toolchain preflight and a bounded process-runner foundation. The complete BuildExecutor is not yet wired into Compile, and a validated Android-native AVR compiler/toolchain has not yet passed an on-device end-to-end acceptance test. Desktop CI builds are reference builds only.

### 3. USB OTG and serial transport

Android apps generally use the Android USB Host API rather than expecting desktop device nodes such as `/dev/ttyUSB0` or `/dev/ttyACM0`. AP-IDE uses the open-source `usb-serial-for-android` library for bridge drivers it recognizes, requests per-device USB permission, and exposes serial-monitor groundwork. Common bridge families include FTDI, CH340/CH341, CP210x and CDC/ACM, but actual support depends on the library's driver table and the device's USB descriptors; the list is not a promise that every board or clone works.

DTR/RTS reset behaviour is board/adapter dependent. It must be tested rather than assumed from a generic description. USB host permission is not root permission, and AP-IDE does not treat USB devices as ordinary Linux serial device files.

### 4. Firmware upload engines

- **AVR STK500v1 path (current limited implementation):** Flash accepts a user-selected Intel HEX file, validates it, then uses a supported USB serial port and STK500v1 protocol for compatible ATmega328P-class bootloaders. It uses 128-byte pages and reports progress. Physical hardware success is not yet verified.
- **Other AVR protocols (planned):** STK500v2/Wiring and other programmer paths require their own explicit protocol implementation or a validated compatible uploader.
- **ESP8266/ESP32 and other platforms (planned):** require platform-specific upload tools/protocols, such as an appropriately validated esptool path. The current STK500v1 uploader must never be used for these targets.
- **Build-to-Flash connection (planned):** Flash should offer the artifact from the last successful build and check that the artifact, selected board and upload protocol agree. Manual HEX selection remains an advanced path, not evidence that Compile is integrated.

### 5. Serial monitor and Bluetooth

The USB serial monitor is a separate transport feature from flashing. It should support a selected device/port, baud rate, receive/transmit, bounded output and clean disconnect/error handling; hardware-specific behaviour still needs device testing. Bluetooth serial is **not implemented**: future Bluetooth Classic SPP or BLE support must be a separate transport adapter with the appropriate Android permissions, pairing/connection handling and protocol-specific read/write tests.

### USB serial transport groundwork

The Android app declares the optional USB host feature and includes the open-source `usb-serial-for-android` library (Mik3y). AP-IDE enumerates devices recognized by the library's default driver table, displays VID/PID and port counts, requests Android USB permission, and provides a basic serial monitor for a selected supported port. The monitor supports configurable baud rate, 8-N-1 framing, UTF-8 receive display, text transmit, optional CR/LF, and bounded output buffering. Automatic reconnect and custom VID/PID driver tables are not implemented. Devices without USB host support can still install the app because the feature is optional. USB OTG adapters, cable wiring, device permissions, baud rates, and physical board compatibility still require hardware testing; CI cannot validate those behaviours.




### Bluetooth connectivity status

Bluetooth serial is **not currently implemented**. The current transport path is Android USB host/OTG using supported USB-serial bridge drivers. Future Bluetooth support should be added as a separate transport adapter (for example, Bluetooth Classic SPP where the board/module supports it, and BLE only with a suitable GATT serial protocol). The UI should let users choose USB or Bluetooth, handle Android Bluetooth permissions and pairing, and expose connection status and reconnection/errors consistently. Bluetooth support must not be described as available until discovery, connect/disconnect, serial read/write, permissions, and device tests pass.

### USB, Flash, Bluetooth and execution-mode summary

- **USB serial monitor:** implemented groundwork; uses the upstream library's supported driver table and Android USB permissions. Physical-device coverage is still required.
- **USB AVR Flash:** implemented path for a user-selected Intel HEX file and compatible ATmega328P-class STK500v1/Optiboot targets. It does not compile the open sketch, auto-detect board/baud, or support ESP32 upload protocols. Physical upload remains unverified.
- **Bluetooth serial:** planned; no Bluetooth transport is currently implemented.
- **Root/non-root switch:** setup and execution-mode selection are present, and Root (advanced) performs a root authorization/status probe. This is not the same as a fully integrated privileged USB stack or custom driver installer.
- **Custom drivers / Keyestudio MAX:** future work; do not claim arbitrary USB VID/PID support or driver installation is available.

### Open-source implementation boundary and upstream components

AP-IDE is an independent implementation; it does not use or depend on ArduinoDroid's proprietary source code, APK internals, or unofficial APK mirrors. The project should build from documented public interfaces and inspectable upstream components whose licences and Android compatibility have been reviewed before integration. Candidate upstreams include Arduino platform cores and their published build recipes, Arduino CLI concepts and package metadata, AVR-GCC/avrdude for compatible targets, and Android USB-serial libraries for supported USB bridge chips. These are candidates to evaluate, not a claim that every component is already integrated or can execute inside AP-IDE's Android process.

A desktop Arduino CLI build or a Termux build is useful as a reference test, but neither proves that the same toolchain can run inside a normal Android app sandbox. Each compiler, linker, uploader, and native dependency must be validated for the device ABI, Android/Bionic runtime, process-launch behaviour, storage permissions, and the selected platform's own build/upload recipes. AP-IDE therefore keeps Compile/Upload readiness blocked until the relevant Android-native path is independently verified. Community APK archives and older alternative apps may inform research, but are not treated as source code or as a substitute for reproducible builds.


### Multi-board platform resolution

AP-IDE is not an Uno-only IDE. The common-board list is a convenience layer, not a closed list of supported hardware. Platform indexes are the source of truth for available core packages, architectures, versions, board metadata, and tool dependencies. Known profiles use an exact package-and-architecture hint to avoid selecting an incompatible core; boards without a built-in profile are resolved dynamically against board names published by configured package indexes. If an index does not publish board names, AP-IDE keeps the catalogue visible rather than incorrectly hiding every possible platform. A catalogue match is only a discovery hint: the selected board's FQBN, core build properties, required tools, compiler compatibility, and upload protocol must still be resolved before building or flashing.

The long-term build path must dispatch through each selected platform's own build properties and tool dependencies rather than hard-coding AVR commands. AVR, Renesas, SAM, ESP8266, ESP32, STM32, and third-party cores may require different compiler binaries, recipes, variants, upload tools, and runtime assumptions. The UNO R3 CI sketch is a reference smoke test for the test harness only; it is not the product's supported-board boundary and does not demonstrate multi-platform compilation on Android.

### Project-pinned core readiness

The Compile readiness evaluator now checks the project's exact pinned core package and version (when configured), rather than treating the SDK Manager's current selection as proof that the project core is installed. If the project pin differs from the selected core and cannot be matched to the selected architecture, readiness remains blocked instead of silently building against another version. A regression test verifies that a missing pinned version is reported as missing even when a different version is installed. This is still a readiness diagnostic, not a compiler.

### Project-board compatibility preflight

The Compile readiness diagnostic now uses the active project's pinned board ID (falling back to the saved board selection) when checking the exact installed core. It reports a missing board selection and blocks the readiness path when a non-empty core board list does not include the requested board; fully qualified IDs such as `arduino:avr:uno` can match the short inventory ID `uno`. If an older core inventory entry has no stable board IDs, AP-IDE explicitly reports that compatibility is unknown rather than claiming it was verified. These are conservative metadata checks only: even a matching board remains blocked until an Android-compatible compiler/toolchain is integrated. JVM tests cover missing, matching, and mismatched board IDs.


### Arduino sketch preprocessing foundation

`ArduinoSketchPreprocessor` now provides a deterministic first stage for `.ino` inputs: it accepts tabs in caller-provided order (primary tab first), validates `.ino` filenames and case-insensitive duplicates, normalizes line endings, removes a leading UTF-8 BOM, joins source tabs, records the included filenames, and adds `#include <Arduino.h>` when a real include directive is not already present (commented-out examples are ignored, and trailing comments are accepted). JVM tests cover ordering, header insertion, commented-out directives, duplicate/path-like names, invalid input, and immutable output metadata. The preprocessor now conservatively inserts prototypes for straightforward top-level function definitions while excluding `setup()` and `loop()`; comments and ordinary string/character literals are masked during candidate detection. Complex C++ declarations, templates, raw strings, and full Arduino CLI preprocessing semantics remain outside this lightweight scanner, and the Compile action does not consume this output yet. It must not be treated as proof of a successful build.

### Deterministic build manifest identity

The Compile readiness report now derives a deterministic manifest fingerprint from the source snapshot hash and the selected board ID plus exact core package/version/architecture. The manifest utility sorts exact library requirements before hashing and rejects incomplete source/core/board identity. Unit tests cover order stability, version sensitivity, and missing/invalid identity. Compile readiness now loads the active sketch's privately stored `ArduinoProjectSettings` and includes its exact library pins in the manifest. The project-pinned board ID takes precedence over the SDK selection; an exact project core pin is used only when the selected architecture can be matched, otherwise the manifest is marked incomplete rather than guessing. The manifest rejects malformed source hashes, invalid core identity, duplicate library names ignoring case, control characters, and more than 256 library requirements. A manifest hash is an input-identity checksum, not a successful build, compiler compatibility check, proof that dependencies are installed, or firmware artifact. A valid manifest can also be exported as deterministic JSON containing the source fingerprint, validated sorted source filenames, board ID, exact core package/version/architecture, exact library versions, and manifest fingerprint. The manifest fingerprint incorporates the validated source filenames as well as the underlying manifest identity, so changing the included tab-name list changes the exported manifest fingerprint. Source filenames in the manifest must use one of the editor's supported source extensions (`.ino`, `.h`, `.hpp`, `.c`, `.cc`, `.cpp`, or `.cxx`); extensionless names and unrelated files such as `.txt` are rejected before export. JVM tests verify filename export, fingerprint sensitivity, and rejection of traversal-like or case-insensitive duplicate names. The in-memory source snapshot normalizes surrounding filename whitespace, rejects path-like names, control characters, filenames longer than 255 characters, and duplicate names after trimming/case-folding, and includes the normalized names and source contents in its SHA-256 fingerprint. Library entries are sorted for stable output, and invalid manifests cannot be exported. This JSON is a reviewable record of intended inputs only; it is not yet consumed by a compiler and does not independently verify installed package contents. When the manifest is valid, the Compile readiness dialog exposes **Copy JSON** and **Save JSON**. Save JSON uses Android's document picker and writes UTF-8 JSON to the user-selected destination; cancelling clears the pending export. The exported file is a configuration record only and does not trigger compilation.


### Versioned build-manifest JSON

Build-manifest JSON now emits `formatVersion` as a JSON number: version 1 for the legacy base representation and version 2 when the validated source filename list is included. Version 1 omits `sourceFiles`; version 2 includes that array. Consumers can use this numeric field to distinguish the schema shapes and avoid silently misreading schema changes. Tests verify the base and extended schema versions alongside stable filename ordering. This remains descriptive metadata and is not compiler input.

### Exact installed dependency readiness

The Compile readiness report now checks the manifest's exact core package/version/architecture against the durable core inventory and each pinned library name/version against the durable library inventory. Missing versions, disabled entries, unreadable inventories, and invalid manifests are reported as blockers. This is a metadata/inventory match only: it does not rehash installed trees, prove the compiler can execute on Android, or enable compilation. JVM tests cover matching pins, missing versions, disabled dependencies, corrupt inventory reports, and invalid manifests.

### Deterministic source snapshot

The Compile readiness report now creates an in-memory source snapshot from the currently open tabs. It rejects missing/duplicate filenames and calculates a SHA-256 fingerprint over filenames and source contents in stable, case-insensitive filename order. The report lists the included tab names and fingerprint so changes can be compared consistently regardless of tab-opening order. This fingerprint is diagnostic metadata only: it is not a compiled artifact, does not include external library/core contents, and does not enable compilation. Unit tests cover ordering stability, source-change detection, duplicate names, and empty snapshots.

## Current status and development roadmap (27 December 2026)

This section summarizes the current implementation and future work. Features described as groundwork or planned below must not be treated as production-ready merely because supporting classes exist.

### Implemented groundwork

- **Android IDE/editor:** native sketch editing, multi-file tabs, document-picker open/save, draft/session persistence, undo/redo, keyboard shortcuts, board/core selection and project settings.
- **Board Manager metadata:** configurable package-index URLs, index refresh and validation, platform/version discovery, exact package/architecture/version selection, durable core inventory, and guarded platform archive staging, validation, extraction and registration. Platform metadata is not an executable compiler installation.
- **Readiness and reproducibility:** project-pinned board/core/library checks, source snapshot fingerprints, deterministic build-manifest JSON, dependency inventory checks, toolchain path/filesystem preflights, basic AArch64 ELF-header checks and a bounded process-runner foundation.
- **Build planning:** ordered platform-property-driven recipe planning with argument tokenization and no shell evaluation. Planning does not execute recipes or create firmware.
- **Sketch preprocessing:** .ino tabs are joined in caller-supplied order; names and duplicates are validated; line endings and BOM are normalized; Arduino.h is inserted when no real include exists. A conservative scanner now attempts prototypes for straightforward top-level function definitions, excluding setup() and loop() and masking ordinary comments and string/character literals. This is not a complete C++ lexer or Arduino CLI-equivalent preprocessor. Templates, raw strings and complex declarations require further compatibility work. The Compile action does not yet consume this output.
- **USB serial:** USB serial discovery, permission requests, a basic serial monitor and an AVR upload path using a selected Intel HEX file.
- **AVR HEX/flash:** the Intel HEX parser checks record structure and checksums, EOF, address records, overlaps and image size. The STK500v1 uploader writes 128-byte pages over a selected USB serial port and reports progress. It is limited to compatible ATmega328P-class AVR bootloaders; ESP32 and other upload protocols are not supported by this uploader.

### Verification status

GitHub Actions is the source of truth: https://github.com/AirysDark/AP-IDE/actions/workflows/build-apk.yml

- Commit 54091f9 / [run #518](https://github.com/AirysDark/AP-IDE/actions/runs/52101269984) passed JVM tests, debug APK build and desktop AVR/ESP32 reference builds.
- The prototype-generation revision failed [run #520](https://github.com/AirysDark/AP-IDE/actions/runs/52104945113): JVM test compilation found incorrectly escaped Java string literals in the new regression test. Production Java compiled in that run, but unit tests failed, so that revision is not verified. The test strings are being corrected; the follow-up must pass its own workflow before being considered green.
- Desktop AVR and ESP32 reference builds validate the CI harness and platform recipes on the CI host only. They do not prove Android-native compilation.
- No physical USB upload test has been completed in this development cycle. Protocol implementation is not hardware validation.

### Next development phases

1. **Restore green CI:** fix Java test-string escaping and pass JVM tests, debug APK assembly and both desktop reference builds on the same commit.
2. **Harden preprocessing:** test multiline signatures, comments between tokens, pointer/reference return types, duplicate definitions, preprocessor directives and unsupported C++ constructs. Skip uncertain candidates rather than emit unsafe prototypes.
3. **Implement BuildExecutor:** consume ordered recipes using the bounded process runner; apply stage working directories and environment; enforce timeouts/output limits; capture diagnostics; verify expected outputs; and produce an artifact record. Success requires every stage to exit successfully and the expected output to exist.
4. **Validate an Android-native AVR toolchain:** establish a reproducible ARM64 Android/Bionic-compatible compiler, assembler, linker, AVR headers/runtime and required sub-tools. Do not assume desktop Linux archives or Termux binaries can be bundled into a normal Android app.
5. **End-to-end compile acceptance:** compile the pinned UNO R3 smoke sketch on Android, verify ELF/HEX output and repeatability, and test errors, cancellation, timeouts, storage and process failures. Enable Compile only for the exact validated toolchain/target.
6. **Connect Compile to the editor:** snapshot sketch tabs and project settings, preprocess, resolve exact core/library/tool dependencies, execute recipes and display diagnostics/artifacts. Keep Compile blocked when prerequisites are missing or unverified.
7. **Connect Flash to build output:** offer the successful build HEX directly, validate board/protocol compatibility and retain manual HEX selection as an advanced path. Test reset timing, baud rates, USB bridge drivers, permissions, interrupted uploads and recovery on hardware.
8. **Expand platform support:** add platform-specific toolchain and upload adapters rather than hard-coding AVR. Add ESP32, Renesas, SAM, ESP8266, STM32 and third-party targets only after their compiler/runtime, recipe and uploader paths pass explicit tests.
9. **Root and non-root modes:** preserve standard Android USB/document-provider use without root; put optional root-only capabilities behind explicit permission and safety checks. Custom driver installation, including the Keyestudio MAX use case, remains future work.
10. **Release quality:** maintain reproducible CI artifacts, versioned toolchain manifests, licence notices, checksums, actionable diagnostics, device compatibility notes and a physical-hardware test matrix.

### Explicit non-goals for this milestone

- Core metadata installation is not compiler installation.
- A valid manifest, executable permission, AArch64 ELF header or successful desktop reference build is not enough to enable Compile.
- Never send AVR STK500v1 commands to ESP32 or incompatible targets.
- Do not claim root-mode driver installation, automatic board/baud detection or reliable physical upload until implemented and tested.

## Current milestone

The app has a native sketch editor, Android document-picker support for opening and saving `.ino` files, persistent recovery for unsaved drafts, a multi-tab sketch structure check that combines all open `.ino` tabs, requires `setup()` and `loop()` across the combined sketch, detects duplicate tab filenames, validates supported source extensions, and warns about unterminated block comments (still not a compiler), a basic editor for saving additional Arduino Boards Manager URLs, and a package-index refresh that downloads and validates JSON indexes off the UI thread, merges configured indexes, reports duplicate package/platform entries, and lists platform names, versions, architectures, and sample board names. The transactional core-install pipeline now moves the structurally validated platform directory into private core storage and registers its exact package/version/architecture in the durable inventory. The SDK Manager now exposes an Installed Core Versions screen to inspect inventory records and enable/disable them in inventory only; it does not delete core files or make compiler tools runnable. The SDK Manager also has a read-only **Check Android install requirements** preflight: it refreshes configured package indexes, matches the selected package/name/version/architecture exactly, and resolves declared tool dependencies only for an explicit Android ABI host label. It refuses to treat desktop Linux tools as Android-native. This is a diagnostic only; it does not download, extract, install, or execute files. The selected-core state dialog also checks the durable inventory for the exact package/architecture/version and reports whether that entry is enabled, disabled, absent, or unreadable. The Compile toolbar action now runs a read-only build-readiness diagnostic: it reports the current sketch, selected core identity, and whether that exact package/version/architecture is present and enabled in the durable inventory, and it names the remaining compiler/toolchain blockers. This diagnostic does not compile code or execute downloaded binaries. The SDK Manager now exposes an experimental guarded **Download, validate & install core** action. It re-fetches the configured indexes, matches the selected package/name/version/architecture exactly, requires complete metadata for every declared dependency on the exact Android ABI host, stages verified archives, validates/extracts them in isolated transaction storage, and installs/registers only the platform directory. The transaction journal is cleared only after the install pipeline has committed the inventory. Failed transactions are preserved for inspection and block an automatic retry while a journal remains. This is not yet a usable compiler installation: tool archives are validated but are not installed/activated, and compilation/uploading remain unimplemented. The SDK Manager now has a confirmed **Clear selected core** action that removes saved platform/dependency metadata and resets the selection state without implying installed files were deleted. The SDK manager can parse available platform versions and their declared tool dependencies, let the user select an exact version, and persist selection metadata with the explicit `NOT_INSTALLED` state. Dependency requirements are displayed for inspection. A host-aware resolver now matches each declared dependency to an exact packager/name/version and exact host entry, and rejects ambiguous, HTTP, malformed-checksum, or incomplete-size metadata; it is a download plan only, not an installer. Platform archive metadata is also normalized and validated by a shared strict validator that rejects non-HTTPS URLs, URL credentials/fragments, non-SHA-256 checksums, and non-positive sizes. The SDK Manager now includes a conservative local-toolchain compatibility diagnostic that reports the device ABI and explains why desktop Linux/Windows/macOS binaries cannot be assumed to run natively on Android. This diagnostic is not proof of compatibility and does not inspect or install archives. `ArduinoArtifactDownloader` now provides a verified download-to-staging primitive for validated archive metadata: it enforces a configurable size cap (512 MiB default, 1 GiB absolute ceiling), disables redirects, checks content length and received byte count, verifies SHA-256, and finalizes only verified files. It does not extract, activate, or execute archives and is not yet wired into an SDK install workflow. `ArduinoArtifactBatchValidator` performs read-only preflight of every staged archive and advances the transaction journal from `STAGED` to `VALIDATED` only when every archive passes. Each staged artifact retains the expected package-index SHA-256, and validation re-hashes the file immediately before inspection to reject same-size tampering or post-download corruption. It currently accepts only ZIP archives satisfying the existing strict inspector limits (100 MiB compressed, 200 MiB expanded, 50 MiB per entry, 5,000 entries). tar.gz, tar.bz2, ZIP64, multi-disk ZIPs, symlinks, path traversal, duplicate/conflicting paths, and oversized archives remain blocked. Validation failures attempt to mark the transaction `ROLLBACK_REQUIRED`. `ArduinoCoreArchiveExtractor` now rechecks each staged archive's SHA-256 immediately before extracting the validated ZIP batch into isolated per-artifact staging directories, streams data under the existing actual-size limits, rejects unsafe paths/duplicates/overwrites, and removes partial extraction output on failure. A failed batch attempts to mark `ROLLBACK_REQUIRED`; successful extraction advances the journal to `EXTRACTED`, a distinct durable state before any future activation. The extractor deliberately uses the current 100 MiB compressed / 200 MiB expanded ZIP inspector policy; larger Arduino core archives, ZIP64 and tar formats remain unsupported until a separate larger-limit inspector is implemented. Extraction is not installation or compiler activation. `ArduinoArtifactBatchValidator` now also confirms every archive is a non-symlink regular file inside the journal's transaction staging directory before digest and ZIP checks. `ArduinoExtractedPackageValidator` now performs a bounded read-only tree scan after extraction, rejects symlinks/non-regular entries and path escapes, enforces file-count/per-file/total-size limits, and requires exactly one non-empty `platform.txt` in the selected platform archive. Layout-validation failures remove the extracted staging trees and mark the transaction `ROLLBACK_REQUIRED`; successful validation leaves it `EXTRACTED`. This is structural validation only and does not prove that a toolchain is Android-compatible or install/activate the core.

`ArduinoCorePreparationPipeline` now composes the staged-batch workflow into one guarded operation: it requires a non-empty batch explicitly recorded as `STAGED` plus a durable `STAGED` journal, validates archive digests and ZIP structure, rejects malformed/duplicate artifact IDs and duplicate archive references, extracts only into isolated staging, and checks the extracted package layout. It returns the validation/extraction/layout reports only after the journal reaches `EXTRACTED`; it never installs files or executes tool binaries. `ArduinoCorePreparationPipelineTest` covers successful preparation and rejection before the required stage. `ArduinoArtifactBatchStager` now prevalidates a selected platform and its exact resolved tool dependencies, rejects generated artifact-ID collisions before any download begins, stages the platform archive and each dependency using the verified downloader, and records `STAGED` or `ROLLBACK_REQUIRED` in the existing journal. It refuses unresolved dependencies and archives above the default 512 MiB staging limit before starting. The stager itself remains a download-to-staging step: the preparation pipeline validates and extracts, and the separate transactional installer can now move only the validated platform directory into managed core storage and register it in the durable inventory. Tool archives remain separate and are not registered as cores; compiler execution is not implemented. No toolchain archives are downloaded or installed. GitHub Actions is configured to build a debug APK.

**Important:** “Check sketch” is only a basic sanity check; it does not compile C++ or verify board-specific APIs, libraries, or toolchain settings. Actual AVR/ESP32 compilation and board uploading are not implemented yet.

## Build an APK

1. Open the [Actions tab](https://github.com/AirysDark/AP-IDE/actions).
2. Select **Build AP-IDE APK**.
3. Select **Run workflow** on the `main` branch, or push a change to start a build automatically.
4. Open the completed workflow run and download the `AP-IDE-debug-apk` artifact.
5. Extract `app-debug.apk` and install it on your Android device. Android may ask you to allow installs from the app used to open the APK.

Debug APKs are for development and testing, not a signed production release. A successful build must be confirmed in the Actions run; repository changes alone do not prove that an APK compiled.

## Local build

Requirements: JDK 17, Android SDK Platform 35, and Gradle 8.9.

```sh
gradle assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk`.

## Main-screen navigation and first-run setup

- The main screen uses a compact, editor-first top bar: **AP-IDE** on the left, then four square quick-action buttons, then the **⋮ main menu at the top-right**. Quick-action order is **Save** (💾), **Compile** (✓), **Flash** (⇧), and **Serial monitor** (≋). Save opens Android's document picker the first time; after a document is saved to a destination that grants write access, AP-IDE remembers that URI and attempts to save back to the same document on later taps. Read-only documents are not remembered as Save destinations. Persisted access depends on the document provider; if access is unavailable, AP-IDE clears the stale target and falls back to the picker rather than claiming the save succeeded. These buttons are accessible-labelled placeholders until compiler, uploader, and USB serial integrations are implemented.

### Top-right main menu layout

The main menu is hierarchical, with categories and nested submenus to keep the editor uncluttered:

```text
⋮ Main Menu
├── Sketch
│   ├── New
│   ├── Open
│   │   ├── Device (Local Storage)
│   │   ├── Sketchbook
│   │   ├── Examples (Built-in & Library)
│   │   └── Dropbox / Google Drive
│   ├── Save / Save As
│   ├── Close
│   └── Delete
├── File
│   ├── New
│   ├── Rename
│   └── Remove
├── Edit
│   ├── Undo / Redo
│   ├── Search and replace
│   ├── Select All / Cut / Copy / Paste
│   ├── Comment / Uncomment
│   ├── Indent / Auto-Format
│   └── Match brace / Go to line
├── Actions
│   ├── Verify / Compile
│   ├── Clear compile cache
│   ├── Upload (USB OTG / Precompiled)
│   ├── Upload using Programmer
│   ├── Burn Bootloader
│   ├── Simulate
│   └── Code Complete
├── Tools
│   ├── Monitor (Serial Monitor)
│   ├── Serial Plotter
│   └── Circuit Editor (when Arduino Uno is active)
├── AI
│   ├── Explain the selection
│   ├── Explain the line
│   ├── Explain the code block
│   ├── Explain the function
│   └── Analyze the output
├── Settings
│   ├── Project Build Settings (app-private per-sketch pins; not compiler-enforced yet)
│   ├── Board Type
│   ├── Manage SDKs / Cores
│   ├── Editor Settings
│   ├── Uploader / Compiler Settings
│   ├── Execution mode
│   ├── Test root authorization
│   └── Permissions & first-run setup
├── Libraries
│   ├── Manage Libraries
│   ├── Add .ZIP Library
│   └── Installed / Available Libraries
├── Misc
│   ├── Troubleshooting / FAQ
│   ├── USB OTG Guide
│   ├── Share / Export Sketch
│   └── Exit
└── Help
    ├── Onboarding
    ├── Application blog
    ├── Privacy Policy
    ├── Troubleshooting
    └── Report the issue
```

**Implemented menu actions:** create/open/save sketches through Android's document picker; `File → New` creates a companion `.h`, `.hpp`, `.c`, `.cc`, `.cpp`, `.cxx`, or `.ino` file in a user-selected sketch folder, remembers that folder for later companion files, opens the new file in the editor, and saves back to that file; close or clear the current editor buffer without deleting saved files; rename the suggested filename; select/cut/copy/paste; search and replace; toggle line comments on selected lines; match braces; go to line; run the source sanity check; open the Boards Manager URL editor; change execution mode; run the explicit root authorization test; share/export source text; and revisit setup.

**Planned or partially implemented actions:** built-in/library examples, cloud-storage shortcuts, undo/redo history, full C/C++ auto-formatting, actual Arduino compilation and cache management, USB OTG upload/programmer/bootloader operations, simulation, code completion, serial plotter, circuit editor, AI provider calls, SDK/core installation, editor/compiler settings, and library management. A basic board-profile picker now persists the selected profile and only exposes the Circuit Editor menu item for Arduino Uno; it does not configure a compiler or uploader. The board-profile picker now also stores a conservative architecture, core-package, and upload-method hint for supported profiles (for example classic Uno → `arduino:avr`, Uno R4 → `arduino:renesas_uno`, ESP32 → `esp32:esp32`, and ESP8266 → `esp8266:esp8266`). SDK Manager shows these hints alongside core selection. These values are planning metadata only: they do not prove that a matching package index is configured, install a core, or enable compilation/uploading. These entries currently show an explanatory message rather than pretending the feature works. The Circuit Editor entry is shown only when the saved board profile is **Arduino Uno**. This is menu visibility only; the circuit editor itself is still a placeholder.

The native Android popup-menu presentation supplies the category/submenu navigation. Saved-file deletion is deliberately not claimed: **Close/Delete/Remove** only clears the current editor buffer and recovery draft, and explicitly does not delete a file already saved on storage.
- On first launch, AP-IDE presents a setup screen where users choose **Non-root (recommended)** or **Root (advanced)** before continuing. Root mode requires a separate confirmation and selecting it does not grant root authorization.
- After first-run setup, AP-IDE checks root status at startup. In non-root mode it only checks common root indicators and does not invoke the root manager. In Root (advanced) mode it runs a fixed `su -c id` identity probe and reports whether `uid=0` is confirmed; the root manager may show its authorization prompt. A failed or unanswered check does not change the selected mode.
- AP-IDE checks shared-storage access at startup. On Android 11 and newer, direct shared-storage browsing uses Android's special **Allow access to manage all files** settings screen; users can decline and continue using the document picker for individual sketches. Older Android versions use the legacy read-storage runtime permission.
- USB/OTG support is not implemented yet. This build does not request camera, microphone, contacts, or location permissions.
- The first-run screen links directly to the Additional Boards Manager URLs editor. Users can revisit setup from the top-right menu and change execution mode there. Android controls system permission prompts; AP-IDE cannot grant every permission in one universal install prompt.

## Development roadmap

Every phase is divided into **four parts** so work can be tracked in smaller, reviewable milestones. Complete the parts in order unless a dependency requires otherwise. Checkboxes describe implementation status, not aspirations; do not mark a feature complete until it is implemented and verified.

### Phase 1 — Reliable editor and project files

#### Part 1 — Editor foundation
- [x] Native Android app shell and debug-APK workflow
- [x] Basic sketch editing
- [x] Keep the current sketch filename visible in the UI and indicate unsaved edits
- [x] Add a line-number gutter synchronized with editor scrolling
- [x] Add go-to-line navigation from the editor menu (one-based line numbers with range validation)
- [ ] Improve editing/navigation

#### Part 2 — File handling and recovery
- [x] Open and save `.ino` files through Android's document picker
- [x] Report cancelled picker actions and missing document URIs
- [x] Keep unsaved editor content recoverable when a document read/write fails
- [x] Warn before discarding edits when opening another sketch or exiting
- [x] Preserve editor text, filename, and dirty state during activity recreation
- [x] Persist dirty drafts locally and restore them after process death
- [x] Clear the recovery draft when the user confirms discarding edits on exit
- [x] Improve document-picker cancellation and missing-URI feedback
- [x] Preserve and re-persist the unsaved draft after open/save errors, with a fallback message when Android provides no exception detail
- [ ] Test provider-specific failures and recovery edge cases on-device

#### Part 3 — Code editing experience
- [x] Add basic newline auto-indentation (inherit leading whitespace and indent four spaces after an opening brace)
- [x] Add matching-brace navigation that ignores strings and comments
- [x] Add lightweight C/C++ syntax highlighting for common Arduino tokens, literals, numbers, and comments
- [ ] Present diagnostics and compiler output in a readable format

#### Part 4 — Projects and verification
- [x] Basic source sanity checks (not a compiler)
- [x] Create a named sketch from a starter template and save it through Android's document picker
- [ ] Organise sketches as named projects and follow Arduino sketch-folder/file naming conventions
- [ ] Add tests for open/save, empty files, unusual filenames, malformed source, and recovery

**Exit criteria:** users can create, reopen, edit, and save sketches reliably without losing unsaved work.

### Phase 2 — Build pipeline and AVR support

#### Part 1 — Build configuration
- [ ] Define board/build configuration (target, FQBN, core, compiler flags, libraries)
- [ ] Define build-job states, cancellation, and artifact locations
- [ ] Specify a stable toolchain/core versioning model
- [ ] Let the user select an exact installed or installable Arduino core version, rather than silently using the latest version
- [ ] Show the selected core version per project and persist it with project build settings

#### Part 2 — Toolchain selection and integration
- [ ] Select an Android-compatible AVR toolchain
- [ ] Review redistribution, licensing, ABI, and device compatibility
- [ ] Integrate the compiler and required Arduino core for one initial AVR target

#### Part 3 — Build user interface and diagnostics
- [ ] Capture compiler stdout/stderr, exit code, and actionable error locations
- [ ] Add a build screen with progress, success/failure, and firmware artifacts
- [ ] Report missing tools, libraries, storage, and configuration problems clearly

#### Part 4 — Caching and validation
- [ ] Cache installed toolchain/core packages and report storage requirements
- [ ] Add reproducible builds for known-good and intentionally broken sketches
- [ ] Verify a real compile from the app on the initial supported target

**Exit criteria:** AP-IDE compiles a known-good sketch for a declared AVR target and reports real compiler failures. Source sanity checks must never be presented as compilation.

### Phase 3 — Board packages, libraries, and settings

**Implementation status (current):** the package catalogue, strict staged core preparation pipeline, and transactional platform-directory installer exist. The installer validates transaction identity, archive digest, extracted-directory provenance and destination containment; it registers the installed platform in the durable core inventory and attempts rollback on failure. The installer is covered by unit tests and is now reachable through an experimental SDK Manager action that re-fetches exact metadata, requires exact Android-host dependency matches, stages checksum-verified archives, prepares them in isolated storage, and installs/registers the platform directory. Tool archives are not installed or activated as compiler tools. It does not install or activate compiler tools, and compilation is not available. The project-settings foundation stores an exact board ID, pinned core package/version, and required library versions in a versioned `.ap-ide-project.properties` file. The editor now exposes **Settings → Project Build Settings**, keyed to the active sketch URI (or the untitled sketch name), and saves the settings atomically in AP-IDE private app storage. Because Android document-picker access often grants a single document rather than a writable project directory, the UI does not claim these settings are beside the sketch or included in exports. The new **Settings → Check Offline Readiness** report compares exact library requirements with the durable enabled-library inventory. It compares an exact pinned core package/version against the durable core inventory, including enabled state and recorded board support. The transactional installer now registers validated platform directories in the inventory. The SDK Manager invokes it through the experimental workflow, but unsupported/missing Android-host tool dependencies block the install; an empty inventory correctly reports a pinned core as missing. A read-only **Inspect interrupted install transaction** action now reports the durable journal stage and whether the staging/destination paths exist. It never auto-resumes, deletes, or rolls back files; manual reconciliation remains required. This report is not proof that a sketch can compile offline; verified archive-cache and compiler/toolchain checks are still missing.

#### Part 1 — Board package catalogue
- [x] Define initial board-package index parsing and display of package/platform metadata
- [x] Add an in-app editor for **Additional Boards Manager URLs**
- [x] Validate custom URLs as complete HTTP/HTTPS URLs with a hostname; deduplicate entries
- [x] Persist custom URLs across app restarts and allow users to edit or clear the list
- [x] Fetch configured package indexes off the UI thread with timeouts and a 5 MB response limit
- [x] Validate the top-level package-index structure and summarize package/platform counts
- [x] Display platform names, versions, architectures, and up to eight board names per platform (limited to 80 displayed platform versions per index)
- [x] Report HTTP, network, and malformed-index errors per URL without stopping other indexes
- [x] Merge successfully fetched package indexes and report duplicate package/platform entries; deduplicate catalogue metadata without modifying installed platform data
- [ ] Show available, installed, and selected board/core versions
- [x] Parse available platform versions into structured package/version/architecture/archive metadata, let users choose an exact version, and persist the selection plus an explicit `NOT_INSTALLED` state (selection does not install files)
- [x] Parse declared `toolsDependencies` for each platform version and show exact package/name/version requirements in the selection details (dependency archives are not yet resolved or installed)
- [ ] Provide a board selection screen with clear supported-target status
- [x] Persist a basic board-profile preference and show the Circuit Editor menu item only for the Arduino Uno profile (profile selection does not enable compilation/upload)

#### Part 2 — Install and update management
- [ ] Download and install board cores/toolchains
- [x] List candidate platform versions from refreshed indexes and persist the chosen package/platform/version metadata
- [ ] List available, installed, and selected versions for each board platform
- [ ] Allow installing, switching between, and removing core versions without silently changing existing projects
- [ ] Verify downloads and handle interrupted or failed installations
- [ ] Support version selection and safe update/recovery behaviour, including rollback to a previously installed version

#### Part 3 — Library management
- [x] Parse bounded Arduino library-index documents into versioned candidates with archive metadata and dependency lists
- [x] Search parsed library candidates by name or summary text
- [x] Add a Libraries menu catalogue browser that searches the official Arduino library index on a worker thread and displays matching versions (Java lambda parameter collision fixed after CI compile failure)
- [x] Show version details, target architectures, archive metadata validity, declared size, and dependency names before any download is considered
- [x] Bound library-index responses and require HTTPS without redirects for the catalogue fetch
- [x] Add a reusable library install pipeline that downloads verified index archives, safely extracts and validates layouts, installs version-specific directories, and records the inventory
- [x] Add safe removal for inventoried libraries with directory staging and inventory recovery on registry-write failure
- [x] Add a catalogue Install action for metadata-valid, dependency-free library versions; perform download, verification, extraction, installation, and inventory updates off the UI thread
- [x] Add an installed-library screen backed by the durable inventory, with details, inventory enable/disable, and safe removal actions (enable/disable does not affect compilation until compiler integration exists)
- [x] Add dependency-first library installation plans with exact-version reuse, circular-dependency rejection, and reverse-order rollback when a package fails; archive metadata and size limits are checked before each download
- [ ] Add library version update/switch actions and connect enabled-library state to the future compiler
- [x] Resolve dependency trees into dependency-first plans; honor exact declared versions, choose the highest dotted version when unspecified, and reject missing dependencies or unsafe archive metadata
- [x] Record exact library version requirements in the project-settings model and app-private per-sketch settings
- [x] Add a durable, atomic library inventory for validated installed versions, with SHA-256 metadata, enable/disable state, and record-only removal
- [x] Connect a reusable installer pipeline to the durable library inventory
- [x] Connect the durable enabled-library inventory to a per-sketch offline-readiness report for exact library-version matching
- [x] Add a durable, atomic Arduino core inventory for validated platform directories, recording exact package/version, architecture, board IDs, archive SHA-256, and enabled state; reject outside-root paths, symlinked paths, malformed metadata, and missing `platform.txt`; supports fully qualified board identifiers and rejects duplicate package/version or board entries
- [x] Connect the durable core inventory to the offline-readiness report so exact pinned core versions are checked against enabled inventory entries, with alternate versions and board-support metadata reported
- [x] Add a transactional installer that moves only the validated platform directory into managed core storage and registers the exact version in the durable core inventory, with identity checks and rollback attempts
- [x] Connect the SDK Manager UI to the guarded core preparation/install pipeline (experimental; tool archives are not yet installed or activated)\n- [ ] Add verified archive-cache accounting to the offline-readiness report

#### Part 4 — Project configuration and offline readiness
- [x] Add a project-local settings format for board ID, exact pinned core package/version, and required library versions
- [x] Persist settings atomically in a versioned `.ap-ide-project.properties` file beside the project
- [x] Validate incomplete core pins and malformed/unsupported settings files
- [x] Add a testable offline-readiness comparison for exact core and library versions against supplied offline inventories
- [x] Add an editor dialog for board ID, exact core package/version pins, and `Library Name=version` requirements, stored in app-private settings keyed to the active sketch identity
- [ ] Persist settings beside the sketch or in an exported project folder through a SAF directory workflow
- [x] Show exact library requirement matches/mismatches from the durable inventory in the offline-readiness report
- [ ] Show storage use, download sizes, verified archive-cache availability, and installed-core availability for each core version
- [ ] Keep projects buildable with their selected core version after newer versions are installed
- [ ] Test repeatable builds with explicitly selected core and library versions

**Exit criteria:** users can configure a supported board and required libraries repeatably, without hidden or ambiguous build settings.

### Phase 4 — USB OTG upload and serial monitor

#### Part 1 — USB discovery and permissions
- [ ] Inspect Android USB host/OTG APIs and device compatibility
- [ ] Discover connected USB devices and request permissions
- [ ] Handle permission denial, disconnects, and reconnects with clear diagnostics

#### Part 2 — First AVR upload path
- [ ] Identify the initial board's bootloader/protocol and uploader requirements
- [ ] Implement upload for the first supported AVR board
- [ ] Report upload progress, errors, and completion separately from compilation

#### Part 3 — Serial monitor
- [ ] Add serial monitor with configurable baud rate
- [ ] Implement connection status, receive display, and transmit controls
- [ ] Handle screen lifecycle, disconnection, and resource cleanup safely

#### Part 4 — Hardware validation
- [ ] Test cable/adapter differences, reconnects, failed uploads, and board reset timing
- [ ] Document tested phones, boards, cables, and known limitations
- [ ] Verify the full compile-upload-serial workflow on real hardware

**Exit criteria:** a supported physical board can be detected, receive a successfully compiled sketch, and exchange serial data over a verified USB OTG setup.

### Phase 5 — ESP32 support

#### Part 1 — Feasibility and toolchain design
- [ ] Evaluate an Android-compatible ESP32 toolchain strategy
- [ ] Measure binary size, RAM, storage, runtime, and device constraints
- [ ] Choose and document an initial ESP32 target and pinned toolchain/core versions

#### Part 2 — ESP32 compiler and core
- [ ] Integrate the selected ESP32 compiler components
- [ ] Install/manage the matching ESP32 board core and dependencies
- [ ] Add ESP32 board selection and build configuration

#### Part 3 — ESP32 upload
- [ ] Determine the supported USB/serial upload path for the selected target
- [ ] Implement upload, progress reporting, and actionable errors
- [ ] Document when USB-to-UART hardware or a particular boot/reset arrangement is required

#### Part 4 — Hardware tests and expansion
- [ ] Compile and upload a test sketch on real hardware
- [ ] Verify ESP32-WROOM and ESP32-S3 separately before claiming support
- [ ] Publish a target/device compatibility matrix and known limitations

**Exit criteria:** at least one explicitly supported ESP32 target compiles and uploads on a documented Android/device/hardware combination. Hardware support must be tested, not inferred from compilation alone.

### Phase 6 — Release quality

#### Part 1 — Automated quality checks
- [ ] Add unit and instrumentation tests
- [ ] Keep the GitHub Actions build green and investigate failures
- [ ] Test editor, file handling, builds, and device disconnect/error paths

#### Part 2 — Release and signing
- [ ] Add versioned release builds and release notes
- [ ] Document secure signing-key handling and reproducible release steps
- [ ] Verify APK installation and upgrade behaviour on supported Android versions

#### Part 3 — Licensing, privacy, and accessibility
- [ ] Audit third-party toolchain and library licences before redistribution
- [ ] Document permissions, local file access, and privacy behaviour
- [ ] Improve accessibility, small-screen layouts, and long-running task cancellation

#### Part 4 — Documentation and release validation
- [ ] Publish a tested compatibility matrix and known-issues list
- [ ] Document installation, troubleshooting, and recovery
- [ ] Run a release checklist against supported boards and Android devices

**Exit criteria:** a reproducible release APK, documented supported configurations, and clear installation, privacy, and troubleshooting guidance.

### Phase 7 — Root and non-root operating modes

AP-IDE must remain usable on ordinary, non-rooted Android devices while offering an explicitly opt-in root mode on rooted devices. Root access is an optional capability, not a requirement for normal editing or supported workflows. The app must never silently elevate a command or assume that an unlocked bootloader means root access is available.

#### Part 1 — Mode detection and user choice
- [x] Check common `su` paths without executing commands or triggering a root-manager prompt; report this only as a root indicator, not proof of usable authorization
- [x] Add a clear mode selector: **Non-root (recommended)** and **Root (advanced)**
- [x] Explain the current limitations and security implications before enabling root mode
- [x] Keep existing editor and catalogue features usable in non-root mode; no root commands are executed in this milestone
- [x] Persist the user's mode choice and show the active mode and root-indicator status visibly

#### Part 2 — Root command boundary and security
- [x] Add a deliberately narrow root-command runner for a fixed `id` identity probe only; no caller-supplied command or arguments are accepted
- [x] Request root authorization only after the user explicitly taps **Test root authorization** while Root (advanced) mode is selected
- [x] Keep sketch source, filenames, URLs, and other untrusted input out of the shell command
- [x] Keep the Android UI running as the normal app user; only the fixed identity probe is delegated to `su`
- [x] Capture the exit status and bounded output, with a 12-second timeout and a clear failure result
- [x] Add a Cancel root test control that terminates the tracked child process and cancel an active test when the activity is destroyed
- [ ] Verify authorization denial, timeout, cancellation, and revoked-root behaviour on a physical device; root-manager prompt dismissal may vary by manager

#### Part 3 — Root-assisted toolchain, custom drivers, and filesystem options
- [ ] Evaluate whether root mode can safely support executable/toolchain locations that non-root Android restrictions prevent
- [ ] Compare app-private storage, shared storage, and root-accessible paths before choosing any installation location
- [x] Define the custom board-support package categories, manifest fields, validation boundary, and Keyestudio MAX implementation path in [Custom driver packages](docs/CUSTOM_DRIVER_PACKAGES.md)
- [x] Implement a strict manifest parser for schema version, package metadata, target features, HTTPS artifact URLs, SHA-256 format, and size limits
- [x] Add JUnit parser tests for valid manifests, schema errors, HTTP URLs, credentials, malformed hashes, size limits, duplicate artifact IDs, malformed JSON, and manifest-size limits
- [x] Implement bounded HTTPS artifact downloads to app-private staging storage, enforce declared and maximum byte counts, reject redirects, and verify SHA-256 before marking an artifact verified
- [x] Add JUnit downloader tests for valid digest, digest mismatch, short/oversized responses, HTTP errors/redirects, and mismatched content length
- [x] Add interrupted-stream cleanup test
- [ ] Confirm the complete test suite in CI
- [x] Add read-only ZIP inspection for traversal/absolute/ambiguous paths, duplicate paths, entry count, and declared expansion limits, with basic unit tests
- [x] Inspect ZIP central-directory metadata and reject Unix symlinks; reject ZIP64/multi-disk archives
- [x] Reject file-as-parent path conflicts and test symlink metadata/path conflicts
- [x] Add staged ZIP extraction that rechecks SHA-256 and size, preflights metadata, enforces actual expanded-byte limits, refuses overwrite, and cleans up failed staging
- [x] Add extraction tests for safe content, digest tampering, existing destination refusal, and traversal rejection
- [x] Add read-only Arduino library layout validation for `src`, `library.properties`, source/header presence, single-root archives, and symlink rejection
- [x] Reject symlinked top-level archive wrappers during library-root discovery and add a regression test
- [x] Add library layout tests for valid layouts, missing metadata/layout, missing source files, multiple roots, and symlinks where supported
- [x] Provide a combined extract-and-validate operation that removes staged files when layout validation fails
- [x] Add an in-memory package inventory state model for validated, active, and disabled versions, with explicit rollback-by-version transitions
- [x] Add inventory tests for duplicate versions, invalid staging directories, activation/switching, rollback, and safe removal preconditions
- [x] Add a durable single-transaction install journal with atomic file replacement, explicit stage transitions, and recovery-state tests
- [x] Reject overlapping staging/destination paths and symbolic-link path components when starting a package transaction; cover both cases with JVM tests
- [x] Add a read-only package file-ownership manifest parser with per-file SHA-256/size metadata, path-traversal checks, case-collision rejection, and canonical containment checks
- [x] Verify listed package files against ownership size and SHA-256 records; report missing files, digest mismatches, and symlinks without modifying the filesystem
- [x] Preflight package staging and destination paths against the app-private directory layout; reject symlinked paths and existing version destinations
- [ ] Support selecting a driver/package source, reviewing its metadata and target compatibility, and installing, updating, disabling, and removing packages with clear status and error logs
- [ ] Prefer app-private or user-selected storage and normal Android APIs; use root only for a specific operation that demonstrably requires elevated access
- [ ] Before any root-assisted installation, verify package integrity (such as a published checksum), show the exact files and destination, and require explicit confirmation
- [ ] Keep board support packages, Arduino core/toolchain packages, and Android kernel/device drivers as distinct package types with separate compatibility checks
- [ ] Detect and explain when a requested driver requires a compatible Android kernel module, kernel build, or vendor support; root access alone cannot add unsupported kernel drivers
- [ ] Keep downloads, checksums, package metadata, and project settings consistent between modes
- [ ] Prevent root mode from changing Android system files or permissions outside an explicit, documented operation

#### Part 4 — Feature parity and device validation
- [ ] Maintain a capability matrix showing which editor, compile, USB, serial, and filesystem features work in each mode
- [ ] Test non-rooted devices, rooted devices with access denied, and rooted devices with access granted
- [ ] Verify failure recovery, cancellation, reboot behaviour, and switching modes without losing projects
- [ ] Document root-management compatibility and warn that root can damage device data or security if misused
- [ ] Keep root mode optional and ensure the app never requires rooting the device

**Exit criteria:** non-root mode remains a safe baseline, while any root-only capability is explicit, narrowly scoped, tested, and documented. Root access must not be represented as automatically enabling USB uploads or bypassing board-level hardware requirements.

## Scope and engineering principles

- **Native Android app:** the APK is the IDE interface and build/upload controller; toolchains must be deliberately selected and integrated, not assumed to exist on Android.
- **Incremental hardware support:** begin with one well-defined AVR target, prove the complete compile/upload cycle, then expand to other AVR boards and ESP32.
- **USB reality:** firmware cannot replace the electrical/interface requirements of USB, UART, or a board's bootloader. Upload support depends on the board and physical connection.
- **Draft recovery:** unsaved source is stored locally in app-private preferences and restored on a fresh launch after process death; successfully opening or saving a sketch clears the recovery draft. Confirming discard on exit also clears it, so an intentionally discarded sketch is not restored on the next launch.
- **Honest status:** distinguish editor checks, successful compilation, and successful hardware upload as three separate outcomes.
- **Core-version selection:** users must be able to choose an exact Arduino platform/core version, install more than one version when storage permits, and pin a project to its chosen version. Updating a platform must not silently change the version used by an existing project.
- **Reproducibility:** record toolchain/core versions, test known examples, and keep CI as the first check for each change.
- **Root and non-root support:** non-root mode is the default-compatible baseline. Root mode is opt-in, requests authorization only for specific tasks, and must never silently elevate commands or be required for core app use. Root does not replace required USB interfaces, bootloaders, or electrical hardware.

## License

License to be selected before public distribution. Review the licenses of all bundled toolchains and libraries before redistributing them.


## Current editor toolbar

The editor toolbar provides these actions:

- **Save** — saves the current sketch to its existing location; an unsaved sketch uses the app's save flow to choose a location and filename.
- **Compile** — reserved for sketch compilation; the real Arduino compiler integration is still in development.
- **Flash** — reserved for uploading compiled firmware to a board; hardware upload integration is still in development.
- **Serial Monitor** — reserved for serial communication; the full serial connection workflow is still in development.
- **Main menu** — contains sketch, editing, tools, board/core configuration, and other app options.

The Save button is immediately to the left of Compile. The mistakenly added **Dave** toolbar button has been removed; no Dave button is part of the intended toolbar.

## Build status

Every push to `main` triggers the **Build AP-IDE APK** GitHub Actions workflow. Check the [latest workflow runs](https://github.com/AirysDark/AP-IDE/actions/workflows/build-apk.yml) for the current build result and APK artifact. A commit is not considered build-verified until its own workflow run succeeds.

The library dependency-plan work rejects circular dependency graphs and rolls back newly installed dependencies in reverse order if a later install fails. The offline-readiness report counts enabled library versions from the durable inventory. A durable `ArduinoCoreInventory` model and unit tests have been added, and the offline-readiness report checks a project's exact pinned core package/version against enabled inventory entries. The transactional core installer registers prepared platform directories in that inventory, and SDK Manager now exposes the installed-core inventory so entries can be inspected and enabled/disabled. These controls currently change inventory state only: they do not activate executable toolchains or enable compilation. The SDK Manager also has a read-only Android install-requirements preflight that refreshes configured package indexes, matches the exact selected platform identity, and resolves tool dependencies against an explicit Android ABI host label. It does not download or install files, and standard Arduino indexes may not publish Android-hosted tool builds, in which case the preflight correctly reports unresolved dependencies rather than substituting desktop binaries.


## Multi-file editor and file operations

- The editor shows selectable file tabs beside the active filename label; switching tabs preserves each open file’s source and unsaved state, and the open-tab list/current tab are persisted locally across app restarts.
- **File → New** creates a companion source/header file in the selected sketch folder and opens it as a tab.
- **File → Rename** renames the selected saved file through Android’s document provider, preserving the entered extension. For an unsaved tab, it renames the tab until the file is saved.
- **File → Remove** asks for confirmation and deletes the selected saved file from its storage provider; this is different from clearing the editor buffer.
- Rename and delete depend on the selected Android storage provider supporting those operations. Open-tab session state is saved locally and restored on a normal app restart or Activity recreation. A newer Android instance-state or crash-recovery draft is merged into the active tab while preserving sibling tabs; restored document access still depends on Android storage-provider permissions. Undo and redo are implemented per open tab with up to 100 snapshots per direction; undo/redo history is saved with the open-tab session and restored across app restarts. The File → Close action closes the selected tab and switches to another open file, or creates a blank sketch when no other tabs remain.

### Tab persistence

- Open file tabs, each tab’s source text, file URI, dirty indicator, cursor/selection range, and active-tab index are stored locally in app preferences so the editor can restore its session after a normal app restart.
- Draft recovery remains a separate safety net for unsaved active edits. If stored tab data is malformed, AP-IDE discards the invalid tab snapshot rather than crashing.
- Persisted document URIs still depend on Android storage-provider permissions remaining available; if access is revoked, the file may need to be reopened.


### Editor history tests

Undo/Redo state is handled by the unit-testable `EditorHistory` class. JVM tests cover undo/redo transitions, clearing redo after a new edit, the 100-snapshot bound, restoring persisted history, and missing history data. Run `./gradlew testDebugUnitTest` to execute the local unit tests.


### Hardware keyboard shortcuts

When a physical keyboard is connected, AP-IDE supports these editor shortcuts:

- **Ctrl+S** — Save the current sketch/file.
- **Ctrl+Z** — Undo in the active tab.
- **Ctrl+Y** or **Ctrl+Shift+Z** — Redo in the active tab.
- **Ctrl+F** — Open the current Search and Replace dialog.

These shortcuts use the same save and per-tab history paths as the on-screen menu. Save still follows Android document-picker permissions and may ask for a destination when no writable save target has been selected.


Additional hardware-keyboard shortcuts:

- **Ctrl+G** — Go to line, with bounds checking against the current file.
- **Ctrl+/** — Comment or uncomment the current line(s) using the existing editor command.


## Board-aware core selection
Board-aware core selection now also guards persisted selections when the user changes board profile: if the new board has an explicit core mapping and the previously selected package/architecture does not match, AP-IDE clears the stale selection metadata and asks the user to select a compatible core. This prevents the SDK summary from silently implying that a core selected for another board is still applicable. Unmapped/custom board profiles do not trigger this automatic compatibility decision. This is metadata consistency only; it does not install or compile a core.


The SDK Manager now includes **Validate selected core metadata**. It checks that a platform version is selected and that its archive URL is HTTPS with no embedded credentials or fragment, its SHA-256 field is correctly formatted, and its declared size is positive. This is a read-only preflight for the selected platform archive only: tool dependencies are not resolved by this button, and it does not download, install, or compile anything.

The SDK core picker now filters the refreshed package indexes by the selected board's exact `packager:architecture` mapping when that mapping is known. It reports a clear no-match message instead of accidentally offering an unrelated core. `Not selected` continues to show the full catalogue. This is still selection/filtering only; installation and compilation remain disabled.


**CI status:** See the [current status and development roadmap](#current-status-and-development-roadmap-27-december-2026) and the [GitHub Actions workflow runs](https://github.com/AirysDark/AP-IDE/actions/workflows/build-apk.yml). Always verify the latest commit's own run; a previous successful APK build does not validate later source changes or prove Android-native sketch compilation.

### Android tool dependency preflight

The SDK Manager's **Check Android install requirements** action is a read-only diagnostic. It fetches configured Boards Manager indexes off the UI thread, finds the exact selected package/name/version/architecture, and resolves declared tool dependencies only when their host label exactly matches the device ABI-derived `android-*` label. Missing Android-hosted tools block the preflight; desktop Linux archives are not treated as Android executables. This action does not stage archives, install packages, or compile sketches. The latest CI run for the preflight change is [52075933777](https://github.com/AirysDark/AP-IDE/actions/runs/52075933777); check its final result before considering that commit verified.


### Android tool dependency resolver tests

The JVM tests now explicitly cover ambiguous exact-host tool entries and reject HTTPS URLs containing embedded credentials or fragments. These checks prevent the Android install preflight from selecting an arbitrary archive or accepting unsafe download metadata. Run `./gradlew testDebugUnitTest`; the latest commits must still pass their own GitHub Actions run before being considered build-verified.


### Android-native compiler executable layout preflight

Added a read-only JVM-testable validator for the future compiler integration. It rejects absolute and traversal paths, symlinked path components, missing/non-regular files, and files without executable permission, and requires the resolved candidate to remain under the managed toolchain directory. It does not chmod files, launch binaries, or claim ABI/runtime compatibility: an executable flag alone is not proof that an ARM64 Android compiler can run. The build remains disabled until an actual compatible compiler and orchestration are implemented and tested.


### Bounded compiler-process runner foundation

Added a reusable process runner for future native tool integration. It passes each argument directly to `ProcessBuilder` without constructing a shell command, validates executable and working-directory paths, applies a timeout, terminates timed-out processes, and caps retained combined stdout/stderr output. Tests cover argument preservation, invalid arguments, output limits, and non-executable candidates. This is infrastructure only: AP-IDE does not yet call it from Compile, verify compiler ABI compatibility, or produce firmware.


### Compiler process timeout regression test

The bounded native-tool runner now has a regression test that launches a short-lived system sleep utility with a deliberately shorter deadline and verifies AP-IDE reports a timeout rather than success, and returns before the utility's natural completion. The test is skipped on environments without a known sleep executable. This validates timeout reporting on the CI host; it does not establish that a future compiler binary is compatible with Android or connect the runner to the Compile button.


### ARM64 compiler binary preflight

Added a read-only ELF header validator for future native toolchain setup. It checks ELF magic, 64-bit class, little-endian encoding, identification version, executable/shared-object type, and AArch64 machine ID. Regression tests cover accepted ARM64 headers and malformed, truncated, wrong-class, wrong-endian, unsupported-version, invalid-type, and wrong-architecture inputs. This is only a basic architecture filter: a Linux/AArch64 binary may still depend on glibc or a missing dynamic linker and fail on Android. AP-IDE must still validate Android/Bionic runtime dependencies and execute a real compiler test before enabling sketch compilation.


### Compiler candidate path hardening

The ARM64 ELF preflight now rejects symbolic links and requires the candidate itself to be a regular file without following links. This prevents the read-only header check from silently inspecting a different file through a symlink. Regression coverage checks directories and symlinks where the CI host permits creating them. This is still only a file-type and ELF-header check; it does not establish that the candidate is trusted, has all runtime dependencies, or can execute on Android. The process runner remains disconnected from Compile until a real Android-compatible compiler is validated end to end.


### ELF header version validation

The compiler-candidate preflight now checks both the ELF identification version and the ELF header's own `e_version` field. Tests cover an invalid header version and truncated headers, in addition to the architecture/type and symlink checks. This remains a lightweight header sanity check, not a full ELF parser or Android runtime-compatibility proof.


### Combined Android compiler preflight

Added `ArduinoAndroidCompilerPreflight`, which composes the existing managed-toolchain path validator and ARM64 ELF header validator. It rejects unsafe relative paths, symlinks, missing/non-executable candidates, and binaries whose basic ELF header does not identify a 64-bit little-endian AArch64 executable/shared object. JVM tests cover a passing synthetic header, wrong architecture, and traversal paths. This preflight is read-only and does not execute the candidate. Passing it does not verify Android/Bionic linkage, dynamic dependencies, compiler sub-tools, or actual compilation, so Compile remains disabled until a real toolchain passes on-device integration tests.


### Android AVR toolchain feasibility investigation

A focused feasibility spike now tracks an Android-native Clang/LLVM AVR candidate, its missing-linker/runtime risks, and the proof required before enabling Compile. See [Android AVR compiler feasibility spike](docs/ANDROID_AVR_TOOLCHAIN_SPIKE.md). Termux provides evidence that native Android Clang can target AVR, but this does not by itself supply a complete Arduino AVR toolchain or establish that Termux binaries can be bundled into AP-IDE.


### UNO R3 compiler acceptance fixture

Added a minimal Blink sketch and a repeatable acceptance checklist for the first end-to-end AVR build target. The fixture defines the expected UNO R3 target, a pinned desktop Arduino CLI reference build, and explicit on-device gates for AVR linking, runtime/header availability, Arduino preprocessing, output comparison, error handling, and repeatability. The fixture is not proof of compilation: Android-native AVR compilation and firmware upload remain unavailable until those gates are passed.

See [UNO R3 toolchain smoke test](toolchain-tests/uno-r3-smoke/README.md).


### Repeatable UNO R3 desktop reference build

The UNO R3 smoke-test fixture now includes `reference-build.sh`. It requires an explicit core version, installs that exact `arduino:avr` version, compiles to a chosen output directory, fails if the expected HEX file is missing or empty, and records the Arduino CLI version, core version, target FQBN, and firmware SHA-256. This creates a reference artifact for comparison with the future Android-native build; it does not build on Android or flash a board.


### Automated UNO R3 desktop reference build

The APK workflow also runs the UNO R3 smoke sketch through Arduino CLI using the pinned `arduino:avr@1.8.6` core. The generated HEX and version/hash report are retained as the `AP-IDE-UNO-R3-reference-build` workflow artifact. This checks the reference fixture and desktop harness; it does **not** validate an Android-native compiler or enable the app's Compile/Flash actions. See [the smoke-test guide](toolchain-tests/uno-r3-smoke/README.md).


### Multi-platform reference builds

The desktop reference CI now uses a shared board-neutral smoke sketch and a reusable reference-build script. Its matrix compiles against a pinned Arduino AVR platform and a pinned Espressif ESP32 platform, records the selected FQBN/core/CLI versions and artifact SHA-256 values, and uploads each build's outputs separately. This is a regression harness for platform-specific build recipes—not an Android compiler proof, not a guarantee that every third-party core is supported, and not evidence of physical board upload. Adding another platform should require a matrix entry and a valid package index/FQBN rather than rewriting the build harness around a specific board.

### Android compiler research

Research into existing Android Arduino IDEs and ARM64 toolchains is documented in [`docs/ANDROID_COMPILER_RESEARCH.md`](docs/ANDROID_COMPILER_RESEARCH.md). It identifies a Termux + Debian/proot workflow as a useful on-device reference, while explaining why a standard Linux ARM64 Arduino CLI binary cannot be assumed to run directly inside AP-IDE. The first target remains a pinned UNO R3 compile; the in-app Compile action stays blocked until the Android runtime/toolchain acceptance test passes.


### Ordered multi-stage recipe planning

The platform build planner now supports an ordered sequence of recipe properties instead of treating a build as one command. This models the compile/link stages used by different Arduino cores and stops at the first invalid or missing recipe, identifying the failing step. Each stage retains its own resolved argv and merged platform/board properties; arguments are tokenized without invoking a shell, so operators such as `&&` remain ordinary tokens and are never executed. JVM tests cover compile/link ordering, missing-stage failure, and empty plans. This is still planning only: it does not validate executable existence, run a compiler or linker, create firmware, or establish Android/Bionic compatibility. The Compile action remains blocked until a real Android-compatible toolchain is integrated and validated.


### Toolchain metadata preflight

A new JVM-testable `ArduinoToolchainPreflight` checks a complete ordered recipe plan against an explicit executable-path inventory, a normalized absolute tool root, and an exact expected/device host identifier. It rejects invalid plans, unverified installs, host mismatches, unlisted executables, non-normalized roots, directory-like executable paths, sibling-prefix paths, and lexically unsafe paths. Tests cover these path-boundary cases. This is still lexical validation only; the installer must separately canonicalize and verify actual files before declaring an install verified. The separate `ArduinoToolchainFileVerifier` now performs a filesystem-level check for an explicit inventory: the root must exist as a directory, every declared executable must be a regular file with executable permission, paths must be canonical and contained under the root, and symlinks are rejected. JVM tests cover valid files, missing/outside files, and symlink rejection. `ArduinoToolchainPreflight.inspectFiles` now composes the lexical preflight with the filesystem verifier, so callers can request both checks in one operation. The added integration test proves that real executable files pass the gate while a missing declared tool blocks it; a successful result still leaves `ready=false`. This verifier still does not inspect binary formats, validate Android/Bionic ABI compatibility, or launch tools. Even when both metadata and filesystem checks pass, execution readiness remains false and compilation stays blocked until an Android-native toolchain is independently validated.


### USB serial discovery and Android permission flow

The serial-monitor action now enumerates USB serial drivers recognized by the upstream library's default probe table and displays the device name, VID/PID, and port count. Selecting a device without permission triggers Android's USB permission prompt; the app registers a package-scoped, non-exported permission receiver on Android 13+ and uses a mutable permission PendingIntent where Android 12+ requires it. Permission is scoped to the attached USB device and does not grant root access.

USB discovery and permission handling are implemented groundwork, and the app now also has a basic serial monitor and a separate AVR Flash toolbar path described below. Unsupported USB bridge chips may not appear in the default probe list. Physical USB-OTG tests on the target phone and representative boards remain required.


### AVR Intel HEX and STK500v1 upload foundation

AP-IDE now includes a strict Intel HEX parser that checks record lengths and checksums, validates EOF and address records, rejects overlaps and oversized images, and emits contiguous 128-byte flash pages padded with `0xFF`. A separate STK500v1 uploader communicates through the existing `UsbSerialPort` abstraction, applies the selected 115200/57600 baud rate and reset-line pulse, synchronizes with the bootloader, writes flash pages, checks each protocol response, and exits programming mode. Unit tests cover HEX parsing and malformed input. These protocol components are used by the Flash toolbar path described below, but no USB board has been tested physically and the target must have a compatible STK500v1 bootloader. Do not use this uploader for ESP32 or other non-STK500 targets.


### Flash toolbar integration

The Flash toolbar now accepts a user-selected Intel HEX file, validates it before USB access, asks for a supported serial device and bootloader speed, requests Android USB permission when needed, then runs the STK500v1 uploader off the UI thread with page progress and explicit success/failure reporting. The initial path is deliberately limited to ATmega328P-class 32 KiB AVR targets with a compatible STK500v1/Optiboot bootloader and supported USB-serial bridge. It does not yet compile the current sketch, auto-detect the target board or baud rate, or support ESP32 and other upload protocols. A protocol acknowledgement is not a substitute for testing on physical hardware.

---

## Pupii Agent — AP-IDE development handover

This section is the persistent project handover for **Pupii**, the AI development agent working on AP-IDE. Read this section before making repository changes, then inspect the current source and GitHub Actions state. Treat the repository itself as the source of truth: this handover summarizes known context, but code, tests, current commits, and workflow results may have changed since it was written.

### 1. Canonical repositories and responsibilities

- **Application being developed:** [`AirysDark/AP-IDE`](https://github.com/AirysDark/AP-IDE)
- **Application source and issues:** [AP-IDE repository](https://github.com/AirysDark/AP-IDE)
- **Primary branch:** `main`
- **Development-agent/plugin repository:** [`AirysDark/AP-IDE-Plugin`](https://github.com/AirysDark/AP-IDE-Plugin)
- **Current application README:** [`README.md`](https://github.com/AirysDark/AP-IDE/blob/main/README.md)
- **APK build workflow:** [Build APK workflow](https://github.com/AirysDark/AP-IDE/actions/workflows/build-apk.yml)
- **Android AVR feasibility notes:** [`docs/ANDROID_AVR_TOOLCHAIN_SPIKE.md`](https://github.com/AirysDark/AP-IDE/blob/main/docs/ANDROID_AVR_TOOLCHAIN_SPIKE.md)
- **Compiler research:** [`docs/ANDROID_COMPILER_RESEARCH.md`](https://github.com/AirysDark/AP-IDE/blob/main/docs/ANDROID_COMPILER_RESEARCH.md)
- **UNO R3 acceptance fixture:** [`toolchain-tests/uno-r3-smoke/README.md`](https://github.com/AirysDark/AP-IDE/blob/main/toolchain-tests/uno-r3-smoke/README.md)

**Repository separation is mandatory:** make application source, tests, build configuration, and AP-IDE product documentation changes in `AirysDark/AP-IDE`. Make Pupii agent/plugin implementation and its skills in `AirysDark/AP-IDE-Plugin` only when the task concerns the agent/plugin. Do not confuse these repositories or put app changes in the plugin repository. The plugin is intended to use the AP-IDE repository as its development repository and its own repository for agent assets, skills, and notes.

### 2. Product goal

Build an independent, native Android Arduino IDE that lets users edit multi-file sketches, select boards and exact core versions, manage package indexes and dependencies, compile sketches using a **validated Android-compatible toolchain**, and upload firmware over supported Android USB OTG connections. The app should support multiple Arduino platform families through metadata and platform-specific recipes rather than being hard-coded to one board.

The initial target device context is a rooted Samsung Galaxy Note20 running Android 13, but the ordinary IDE must also work in non-root mode and must not require root for normal editing or supported Android USB Host API operations.

ArduinoDroid is an architectural reference only. AP-IDE must remain an independent implementation; do not use proprietary source, reverse-engineered internals, or unverified APK contents as a code dependency.

### 3. Product requirements recorded so far

- Native Android IDE UI with a sketch editor and multiple file tabs.
- **File menu:** New creates another file in the current sketch; the new file appears as a selectable tab beside the current `.ino` tab. Rename changes the selected file's name. Remove deletes the selected file after an appropriate confirmation. Tab selection switches the active file.
- Sketch/document open and save, draft/session persistence, undo/redo, keyboard shortcuts, board selection, core selection, and project settings.
- Configurable Boards Manager package-index URLs; refresh/validate indexes; discover platforms, boards, package versions and architectures.
- Allow selection and pinning of exact board/FQBN, core package, architecture, core version, and library versions for a project.
- Multi-board architecture: use each platform's properties, recipes, tools, variants, dependencies and uploader configuration. Do not assume every board is AVR.
- End-to-end compile pipeline: deterministic source snapshot, Arduino `.ino` preprocessing, compile core/sketch/libraries, archive/link as required, convert output where required, validate artifacts, and provide actionable diagnostics.
- USB OTG serial discovery and permissions through Android APIs and supported USB-serial drivers; serial monitor; a validated platform-specific Flash path.
- Keep editing and ordinary functionality available in **non-root mode**. Root mode is optional and explicitly authorized. A root status check does not equal a privileged USB implementation.
- Future root-only/custom driver work, including investigation of the Keyestudio MAX board, must be isolated, explicitly authorized, and documented honestly. Arbitrary driver installation is not currently implemented.
- Bluetooth serial is a future feature, not an existing capability.
- Keep README and other docs updated with each meaningful implementation; distinguish implemented, groundwork, planned, and verified on physical hardware.
- Work incrementally and autonomously: inspect the repository, identify the highest-value concrete blocker, implement a coherent change, test it, review the diff, update docs, and report the exact result. Do not ask the user to restate these recorded goals.

### 4. Known implementation state at the time this handover was added

These are known from prior repository inspection and must be re-verified against current code before relying on them.

**Editor and project state**
- Native editor, file tabs, document-picker open/save, draft/session persistence, undo/redo, keyboard shortcuts, board/core selection and project settings exist.
- The File menu's New/Rename/Remove and tab behaviour is a user requirement; inspect the current implementation and tests before assuming every detail is complete.
- Project settings store board/core/library pins and are used by readiness checks and build-manifest generation.

**Boards Manager and inventories**
- Package-index URLs, index refresh/validation, platform/version discovery, exact package/architecture/version selection, durable core inventory, and guarded platform archive staging/extraction/registration have groundwork.
- Core/platform metadata installation is **not** equivalent to installing an executable compiler toolchain.
- Readiness checks project-pinned core and library versions, board compatibility where metadata permits, enabled state, inventory readability and source identity. Unknown board metadata must be reported as unknown rather than falsely verified.

**Source identity and preprocessing**
- Source snapshots normalize and validate names and content and produce SHA-256 fingerprints.
- Deterministic build-manifest JSON includes validated source filenames and exact board/core/library identity; the manifest is an input record, not firmware or proof of a successful build.
- `ArduinoSketchPreprocessor` joins tabs in caller-provided order (primary tab first), normalizes line endings, strips a leading UTF-8 BOM, validates `.ino` names, inserts `Arduino.h` when appropriate, and conservatively generates prototypes for simple function definitions.
- The prototype scanner is not a complete C++ parser; templates, raw strings and complex declarations may not be handled correctly. The Compile action was previously documented as not consuming this output. Verify whether that is still true before changing claims.

**Build and toolchain foundation**
- Platform recipe planning supports ordered stages and argument tokenization without shell execution.
- The bounded process runner uses `ProcessBuilder`, validates executable/working-directory paths, enforces a timeout, kills timed-out processes, and caps retained combined output.
- Toolchain preflight validates paths, executable-file properties and basic ARM64 ELF header properties. These checks do **not** prove Android/Bionic compatibility or that compiler sub-tools can execute.
- Android-native AVR compiler research and a UNO R3 desktop reference acceptance fixture exist.
- The full BuildExecutor has previously been documented as not connected to Compile. Do not enable Compile merely because recipe planning, a process runner, an ELF header check, or a desktop reference build exists. First integrate and validate a complete Android-compatible toolchain on a real Android device.

**USB serial, monitor and Flash**
- USB host discovery uses the upstream `usb-serial-for-android` library's default driver table and Android's per-device USB permission flow.
- Serial monitor groundwork supports configurable baud, 8-N-1, UTF-8 receive display, text transmit, optional CR/LF and bounded output buffering. Driver coverage depends on the upstream library and device descriptors; physical testing remains necessary.
- Intel HEX parser validates record lengths/checksums, EOF/address records, overlaps and size, and produces 128-byte flash pages padded with `0xFF`.
- STK500v1 uploader and Flash toolbar path support a manually selected HEX file for compatible ATmega328P-class bootloaders, with selected baud, reset pulse, sync, page writes, acknowledgements and progress reporting.
- Flash does not yet mean “compile the current sketch and flash it.” The documented path does not auto-detect board/baud, does not support ESP32 protocols, and has not been physically verified unless a newer test explicitly proves otherwise.
- Never use STK500v1 for ESP32 or other incompatible targets.

**Root and Bluetooth**
- Root/non-root mode selection and a root authorization/status probe exist in the documented implementation.
- No complete privileged USB stack or arbitrary custom USB driver installer is established by the root probe.
- Bluetooth transport is not implemented unless newer source and tests prove otherwise.

### 5. Build and CI truth

Keep these separate:
1. JVM unit tests passing.
2. Android debug APK assembly passing.
3. APK artifact successfully uploaded by GitHub Actions.
4. Desktop Arduino reference compilation passing.
5. Android-native Arduino compilation passing on a device.
6. Firmware upload verified on physical hardware.

A success at one level does not prove any later level.

Previously known CI baseline:
- Commit `16615788e30e06b4d9c70cafe869af1c3e50cea1` had workflow run [#521](https://github.com/AirysDark/AP-IDE/actions/runs/52105348648), reported successful for the AVR UNO desktop reference build, ESP32 desktop reference build, and debug APK build including JVM tests and artifact upload.
- A subsequent README-only commit was `745e268888ea6f17b43c271d1e7d4f520e2e176d` (message: `Document full Android build, USB upload, root and Bluetooth architecture`). Its own workflow result had not yet been checked when this handover was prepared.
- These historical statuses are not current status. Every work session must inspect the latest commit and its own Actions run before claiming CI is green.

The workflow is [`.github/workflows/build-apk.yml`](https://github.com/AirysDark/AP-IDE/blob/main/.github/workflows/build-apk.yml). It has used JDK 17, Gradle 8.9 and Android SDK 35, runs JVM unit tests and assembles a debug APK, and runs pinned desktop reference builds for Arduino AVR 1.8.6 and ESP32 3.0.7. Re-inspect the live workflow because versions and jobs may have changed.

### 6. Required workflow for Pupii

At the start of every AP-IDE development task:

1. Read this handover and the relevant README sections.
2. Inspect the latest `main` commit, working repository state where available, current Actions runs, and job logs. Verify whether the latest APK artifact exists.
3. Inspect the relevant implementation and tests before proposing edits. Search for existing classes/functions rather than creating duplicates.
4. Select one focused change that improves real functionality or closes a verified correctness gap.
5. Implement source and regression tests together. Keep platform-specific logic separate and preserve multi-board extensibility.
6. Run the narrowest relevant tests, then the complete JVM tests and APK build when available. Check the actual workflow result; do not infer success from a commit or an earlier run.
7. Review changes for unsafe paths, shell injection, untrusted archive extraction, invalid URL handling, unbounded output, UI-thread blocking, Android permission regressions, secrets, and misleading documentation.
8. Update this README or a focused document with real outcomes and limitations. Never claim physical-device testing unless it happened.
9. Commit/push only through the available authorized GitHub workflow. Read the current file and its blob SHA before using the contents API; never overwrite stale content. Do not force-push, delete repositories/files, or merge pull requests without explicit authorization.
10. Report the changed files, commit SHA/link, tests and CI outcomes, APK artifact link if verified, remaining blockers, and the single highest-value next step.

### 7. Prioritized development plan

1. **Establish current baseline:** verify the newest commit's APK workflow and artifact; fix any current build/test regression first.
2. **Audit Compile integration:** trace the UI action through readiness, source snapshot/preprocessing, recipe resolution, toolchain verification, process execution, diagnostics and artifact checks. Identify the exact missing link and add tests.
3. **Prove a supported Android-native toolchain:** select a legally redistributable, complete compiler/linker/tool dependency set; validate ARM64 Android/Bionic runtime, dynamic dependencies, execution and reproducible UNO R3 build on the target device. Keep Compile blocked until acceptance criteria pass.
4. **Implement BuildExecutor:** execute validated platform recipes in order, resolve substitutions/properties without a shell, bound time/output, stop at first failed stage, validate expected outputs, and surface logs/errors. Add JVM tests using controlled fake executables.
5. **Connect Build to Flash:** expose only a validated artifact from the latest successful build and check target/protocol compatibility; preserve manual HEX flashing as a clearly separate advanced path.
6. **Physical USB acceptance:** test USB OTG, permission grant/denial, disconnects/timeouts, serial monitor, reset behaviour and an actual compatible AVR upload.
7. **Add platform families separately:** validate ESP32 compiler and uploader as their own toolchain/protocol path; then add other architectures through metadata and recipe configuration.
8. **Continue editor and dependency work:** verify New/Rename/Remove/tab selection; improve project library management and exact dependency resolution without claiming installation from metadata alone.
9. **Root/custom drivers and Keyestudio MAX:** investigate only after normal USB/compile foundations are stable; require device-specific evidence, explicit authorization and clear safety/compatibility limits.
10. **Bluetooth serial:** implement as a separate transport adapter with Android permissions, pairing/discovery, connection lifecycle, read/write and tests; document as planned until complete.

### 8. Notes and continuity for the agent

Use the plugin repository's root `notes/` directory for durable, topic-specific development notes (for example, `notes/flasher.txt`, `notes/toolchain.txt`, or `notes/ci.txt`) when that directory and the GitHub tools are available. Notes should capture verified facts, relevant file paths, test commands/results, current blockers and next actions—not credentials, tokens, signing keys, or private secrets. Keep notes focused and update existing topic notes instead of creating duplicates. A note is supporting context, not a replacement for checking the live application repository.

The agent's persistent skill should identify `AirysDark/AP-IDE-Plugin` as the agent/plugin repository and `AirysDark/AP-IDE` as the application development repository. The GitHub connection must be used to inspect and modify the correct repository; if permissions or tool access are missing, state that limitation and provide the exact required action rather than claiming work was pushed.

**Operating rule:** build verified functionality, preserve an honest boundary between implemented and planned features, and continue from the highest-priority unresolved engineering task. This handover is intentionally comprehensive, but the live source and latest CI run always take precedence over historical notes.

### Android ARM64 AVR toolchain workflow

The manual workflow `.github/workflows/build-android-avr-tools.yml` checks the Termux aarch64 package inventory, builds the official `arduinoOTA` 1.3.0 source for Android ARM64, and fetches the AVR core source archive. It deliberately stops before publishing a release or `package_android_index.json`: the current proposal does not establish that Termux packages provide Arduino's exact AVR-GCC/AVRDUDE versions, that all runtime shared libraries are bundled correctly, or that the binaries can execute and upload over Android USB. This fail-closed gate prevents AP-IDE from advertising unvalidated archives as installable. A release index should only be enabled after the workflow has a pinned Android-native AVR compiler/uploader, verifies ELF ABI and dynamic dependencies, runs a real compile smoke test, and validates the intended upload transport.

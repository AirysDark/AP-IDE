# AP-IDE

AP-IDE is a native Android Arduino IDE project, designed to run on Android phones such as the Samsung Galaxy Note20. The goal is to develop, compile, and eventually upload Arduino sketches directly from Android, with support planned for classic Arduino boards and ESP32 devices.

## Current milestone

The app has a native sketch editor, Android document-picker support for opening and saving `.ino` files, and a lightweight source sanity check. GitHub Actions is configured to build a debug APK.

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

## Development roadmap

The roadmap is ordered by dependencies: first make the editor dependable, then add a real compiler, and only then build board upload and hardware workflows. Checklist items are goals, not claims that the feature already exists.

### Phase 1 — Reliable editor and project files

- [x] Native Android app shell and debug-APK workflow
- [x] Basic sketch editing
- [x] Open and save `.ino` files through Android's document picker
- [x] Basic source sanity checks
- [x] Keep the current sketch filename visible in the UI and indicate unsaved edits
- [ ] Add line numbers, auto-indentation, matching-brace support, and improved editing/navigation
- [ ] Add C/C++ syntax highlighting and readable compiler-output presentation
- [ ] Support organising sketches as named projects and handling Arduino's sketch-folder/file naming convention
- [x] Warn before discarding edits when opening another sketch or exiting\n- [x] Preserve editor text, filename, and dirty state during activity recreation\n- [ ] Add process-death recovery and tests for file open/save, unusual filenames, and malformed source
- [ ] Add tests for file open/save, empty files, unusual filenames, and malformed source

**Exit criteria:** users can create, reopen, edit, and save sketches reliably without losing unsaved work.

### Phase 2 — Build pipeline and AVR support

- [ ] Define a board and build configuration model (board target, FQBN, core, compiler flags, libraries)
- [ ] Select and document an Android-compatible AVR toolchain and its redistribution/licensing requirements
- [ ] Integrate the AVR compiler and required Arduino core for a first supported AVR target
- [ ] Capture compiler stdout/stderr, exit code, and actionable error locations
- [ ] Add a build screen showing progress, success/failure, and generated firmware artifacts
- [ ] Cache installed toolchain/core packages and report storage requirements
- [ ] Add reproducible build tests using known-good and intentionally broken example sketches

**Exit criteria:** AP-IDE can compile a known-good sketch for a declared AVR board target and clearly report a real compiler failure. A source sanity check must never be presented as a successful compilation.

### Phase 3 — Board packages, libraries, and settings

- [ ] Add board/core and library management with versions and install status
- [ ] Define package indexes, download verification, storage layout, and update/recovery behaviour
- [ ] Support library dependency resolution and explain missing-library errors
- [ ] Add project-specific board and build settings
- [ ] Provide clear storage, download-size, and offline-availability information

**Exit criteria:** users can configure a supported board and required libraries repeatably, without hidden or ambiguous build settings.

### Phase 4 — USB OTG upload and serial monitor

- [ ] Inspect Android USB host/OTG APIs and test device compatibility
- [ ] Implement USB device discovery, permission requests, disconnect handling, and clear diagnostics
- [ ] Implement upload for the first supported AVR board using the correct bootloader/protocol and uploader
- [ ] Add serial monitor with configurable baud rate, connection status, and safe lifecycle handling
- [ ] Test cable/adapter differences, permission denial, reconnects, failed uploads, and board reset timing
- [ ] Document tested phones, boards, cables, and known limitations

**Exit criteria:** a supported physical board can be detected, receive a successfully compiled sketch, and exchange serial data over a verified USB OTG setup.

### Phase 5 — ESP32 support

- [ ] Evaluate a compatible ESP32 compiler/toolchain strategy for Android, including binary size, RAM, storage, and execution constraints
- [ ] Integrate the ESP32 board core and required compiler components with explicit versioning
- [ ] Add ESP32 board selection and build configuration
- [ ] Implement and test the appropriate upload path for supported ESP32 USB/serial hardware
- [ ] Verify compatibility with ESP32-WROOM and ESP32-S3 targets on real hardware
- [ ] Document targets that need a USB-to-UART bridge or a particular boot/reset arrangement

**Exit criteria:** at least one explicitly supported ESP32 target can compile and upload a test sketch on a documented Android/device/hardware combination. Support must be verified on hardware rather than inferred from successful compilation alone.

### Phase 6 — Release quality

- [ ] Add automated unit/instrumentation tests and keep the GitHub Actions build green
- [ ] Add versioned release builds, signing guidance, and release notes
- [ ] Audit third-party toolchain and library licences before bundling or redistributing them
- [ ] Improve accessibility, small-screen layouts, error messages, and long-running task cancellation
- [ ] Publish a tested compatibility matrix and known-issues list

**Exit criteria:** a reproducible release APK, documented supported configurations, and clear installation, privacy, and troubleshooting guidance.

## Scope and engineering principles

- **Native Android app:** the APK is the IDE interface and build/upload controller; toolchains must be deliberately selected and integrated, not assumed to exist on Android.
- **Incremental hardware support:** begin with one well-defined AVR target, prove the complete compile/upload cycle, then expand to other AVR boards and ESP32.
- **USB reality:** firmware cannot replace the electrical/interface requirements of USB, UART, or a board's bootloader. Upload support depends on the board and physical connection.
- **Honest status:** distinguish editor checks, successful compilation, and successful hardware upload as three separate outcomes.
- **Reproducibility:** record toolchain/core versions, test known examples, and keep CI as the first check for each change.

## License

License to be selected before public distribution. Review the licenses of all bundled toolchains and libraries before redistributing them.

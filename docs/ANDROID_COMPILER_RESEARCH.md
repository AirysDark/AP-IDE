# Android Arduino compiler research

**Research date:** 2026-12-27  
**Target:** AP-IDE on Android 13 / ARM64 (Samsung Galaxy Note20), with UNO R3 / ATmega328P as the first compile target.

## Executive finding

A fully on-device Arduino workflow is demonstrably feasible in the Android ecosystem, but the research does **not** establish that a standard Linux ARM64 Arduino CLI archive can be executed directly from an ordinary Android app's private directory. AP-IDE should stop treating “ARM64” as sufficient proof of runtime compatibility and should build its first end-to-end compiler prototype against the existing Arduino AVR core/build recipe before enabling Compile.

The most useful new lead is [mikey-7x/mikey-hexoid](https://github.com/mikey-7x/mikey-hexoid), which documents an ARM64 workflow on Android using Termux with Debian/proot, Arduino CLI, and Arduino cores. Its installer uses Debian package management and installs a Linux ARM64 Arduino CLI binary. This is a **userland/proot reference workflow**, not evidence that the same Linux binary can be executed directly by AP-IDE. Treat the repository as a research lead and a possible manual test environment, not as code to copy blindly or as a drop-in Android library.

## Findings

### 1. Existing Android IDEs prove the user workflow

- [ArduinoDroid](https://play.google.com/store/apps/details?id=name.antonsmirnov.android.arduinodroid2) advertises on-device sketch compilation, offline use after tool downloads, USB upload, and serial monitoring for AVR boards among others.
- The [ArduinoDroid website](https://arduinodroid.com/) describes a built-in AVR-GCC toolchain and generated HEX output.
- These are evidence that a phone-based IDE workflow is practical. The public information reviewed here does not establish that ArduinoDroid's implementation is open-source or reusable by AP-IDE; do not assume its compiler binaries or code can be copied.

### 2. Arduino CLI is the right build orchestration reference, not the compiler by itself

- [Arduino CLI compile documentation](https://docs.arduino.cc/arduino-cli/commands-reference/arduino-cli_compile) documents the command-line build interface and board FQBN selection.
- [Arduino CLI installation documentation](https://docs.arduino.cc/arduino-cli/installation) publishes Linux ARM64 binaries, but a Linux ARM64 build is not automatically an Android/Bionic-native executable.
- Arduino's [IDE repository](https://github.com/arduino/Arduino) describes the separate AVR core and GNU AVR toolchain components. A complete build needs the sketch preprocessing/build recipe, the selected board core, AVR compiler/binutils, AVR libc/runtime and board-specific build properties—not just the `arduino-cli` executable.

### 3. Termux/Debian is a useful prototype environment, with an important boundary

- [mikey-hexoid](https://github.com/mikey-7x/mikey-hexoid) documents installation inside Debian on Termux, then installs Arduino CLI and Arduino cores. Its installer uses `apt`, which is a strong signal that this route depends on a Debian userland rather than being a ready-made Android SDK component.
- The [Termux execution environment notes](https://github.com/termux/termux-packages/wiki/Termux-execution-environment) explain Termux's Android/Bionic execution environment and app-private prefix. Android's native runtime and a glibc-based Debian userland are not interchangeable by default.
- A Termux + Debian/proot UNO R3 compile is a good way to validate the sketch fixture, core version, and expected build outputs on the actual phone. It does not solve how AP-IDE will run the same toolchain inside its own app sandbox.

### 4. Termux packaging is not a ready-made dependency

A [Termux User Repository request for arduino-cli](https://github.com/termux-user-repository/tur/issues/2278) was closed as “not planned.” This does not mean Arduino CLI cannot be used on Android; it means AP-IDE should not assume there is a maintained, installable Termux package it can depend on without additional engineering.

## Recommended technical decision

**Use a two-track proof-of-concept, keeping AP-IDE's Compile action disabled until the in-app track passes.**

1. **Reference track (fastest):** Run the pinned UNO R3 smoke sketch using Arduino CLI and `arduino:avr@1.8.6` in desktop CI. This is now automated in `.github/workflows/build-apk.yml` and produces a reference HEX/report artifact when the job passes.
2. **On-device feasibility track:** On the Note20, use a user-managed Termux + Debian/proot environment to attempt the exact same pinned build. Record Android version, ABI, CLI version, core version, command, exit code, HEX SHA-256 and flash/RAM report. Do not make root access or SELinux changes a prerequisite for compiling.
3. **In-app runtime track:** Choose one supported architecture only after a real test. Candidate approaches are:
   - Build/port the required tools for Android/Bionic ARM64 and package them in AP-IDE's private files directory; or
   - Bundle a controlled userland/runtime solution, if licensing, size, startup time, sandbox behaviour, and maintenance are acceptable.
   
   The Linux ARM64 Arduino CLI archive alone is not sufficient proof for either approach. The compiler, linker, AVR runtime, core tools, and any required interpreters must all run under the chosen runtime.
4. **Build integration:** Convert the selected board's `platform.txt`/recipe properties into an argument-vector build plan. Preserve arguments without shell concatenation, use bounded logs/timeouts, isolate temporary build directories, and report non-zero exits accurately.
5. **Acceptance gate:** Compile the Blink fixture on the phone from a clean AP-IDE-managed toolchain install; verify a non-empty valid HEX and sensible memory report; repeat with the same inputs; compare against the desktop reference. Only then enable Compile for UNO R3.
6. **Upload is separate:** Test USB host permissions, supported USB-serial bridges, bootloader reset and avrdude upload independently. Root mode must not be used as a substitute for Android's normal USB permission flow.

## What not to do

- Do not enable Compile based only on a core being downloaded or a tool archive being ELF/AArch64.
- Do not execute unverified third-party install scripts or binaries automatically inside AP-IDE.
- Do not silently use a desktop Linux toolchain archive as if it were Android-native.
- Do not conflate desktop CI success, Termux/proot success, in-app compilation, and physical board upload. They are four separate results.

## Immediate next implementation step

Add a reproducible manual on-device test record for the UNO R3 fixture and use it to determine whether the pinned build succeeds under Termux + Debian/proot on the actual Note20. In parallel, inspect the exact AVR tool archive and runtime dependencies for the selected core. This provides concrete compatibility evidence before investing in a full Android-native port.

## Sources

- [Mikey:hexoid repository and installation notes](https://github.com/mikey-7x/mikey-hexoid)
- [ArduinoDroid on Google Play](https://play.google.com/store/apps/details?id=name.antonsmirnov.android.arduinodroid2)
- [ArduinoDroid website](https://arduinodroid.com/)
- [Arduino CLI compile reference](https://docs.arduino.cc/arduino-cli/commands-reference/arduino-cli_compile)
- [Arduino CLI installation and available binaries](https://docs.arduino.cc/arduino-cli/installation)
- [Arduino IDE repository and toolchain references](https://github.com/arduino/Arduino)
- [Termux execution environment](https://github.com/termux/termux-packages/wiki/Termux-execution-environment)
- [Termux User Repository arduino-cli package request](https://github.com/termux-user-repository/tur/issues/2278)

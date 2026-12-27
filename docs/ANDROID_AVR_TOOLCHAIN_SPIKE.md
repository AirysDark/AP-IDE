# Android AVR compiler feasibility spike

Status: **candidate identified; not yet validated as a complete Arduino build toolchain**.

## Finding

Termux maintainers document that Termux executables are built for Android's Bionic runtime and run natively on Android. A Termux package discussion also records that the packaged Clang can expose an AVR target, while an earlier attempt to produce a final AVR image failed because the AVR linker was missing; a later comment suggests trying LLD. This is enough to justify a small controlled proof-of-concept, but not enough to claim Arduino compatibility.

References:
- Termux execution model and Bionic-vs-glibc distinction: https://github.com/termux/termux-packages/wiki/Termux-execution-environment
- Termux AVR package discussion and Clang/LLD notes: https://github.com/termux/termux-packages/issues/561
- Arduino's reference AVR toolchain components and packaging: https://github.com/arduino/toolchain-avr
- Arduino IDE's tool/core/library architecture: https://github.com/arduino/Arduino

## Decision

Investigate an **AP-IDE-owned Android-native Clang/LLVM AVR toolchain** rather than assuming desktop Linux AVR GCC binaries will run on Android. Do not make AP-IDE depend on Termux being installed: Termux package files are built for its own private prefix and app package identity, so they are not a portable drop-in bundle for another APK.

This is a candidate direction only. No external toolchain binary is being downloaded or bundled by this change.

## Required proof-of-concept gates

1. Build or obtain a redistributable Android/Bionic ARM64 Clang executable with AVR backend support, plus a compatible LLD linker.
2. Confirm `clang --print-targets` includes AVR and record exact compiler/linker versions and source revisions.
3. Produce a minimal AVR object file and link it to an ELF using LLD; confirm the expected AVR machine/format with an appropriate inspection tool.
4. Supply the exact AVR device headers, startup/runtime objects, and AVR libc equivalents needed by the chosen Arduino core. Clang's AVR backend alone is not a complete Arduino toolchain.
5. Compile a minimal UNO R3 sketch against a pinned Arduino AVR core and bundled core libraries, including Arduino's sketch preprocessing/build recipe requirements.
6. Compare output behavior and memory reporting against a known-good desktop Arduino CLI build for the same core, board options, and sketch.
7. On a real ARM64 Android device, run the binaries from AP-IDE's app-private executable storage, capture bounded output, and verify no missing dynamic libraries or linker failures.
8. Only after those gates pass, wire the build pipeline into Compile. Keep firmware upload as a separate milestone requiring a compatible USB/serial path and tested avrdude-equivalent uploader.

## Known gaps

- AVR target support does not provide the AVR linker, AVR libc, Arduino core, or sketch preprocessing automatically.
- Standard Arduino AVR package indexes commonly target desktop host platforms; desktop Linux ARM64 ELF binaries are not presumed compatible with Android/Bionic.
- Android app-private storage and executable policy must be tested on-device. Do not extract executables to shared storage.
- Root access is not a substitute for a compatible compiler runtime or a supported USB interface.
- No compile or upload feature should be marked complete based on this feasibility document.

## Exit criteria

The spike succeeds only when a minimal UNO R3 sketch produces a valid firmware image on-device from a clean app-private toolchain install, with reproducible inputs and a test record. Until then, AP-IDE's Compile action must continue to report the real blocker rather than claim a build succeeded.

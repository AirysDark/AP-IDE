# UNO R3 toolchain smoke-test fixture

This fixture is the first end-to-end acceptance sketch for AP-IDE's future Android-native AVR toolchain. It is deliberately small and uses only the Arduino core API.

## Target

- Board: Arduino Uno R3 / ATmega328P
- Core package: `arduino:avr`
- Core version: must be pinned in the test record before comparison
- Sketch: `SmokeTest.ino`

## Reference build

CI runs this reference build on Ubuntu with Arduino CLI and pins `arduino:avr` core version `1.8.6`. The resulting HEX and `reference-build.txt` are uploaded as the `AP-IDE-UNO-R3-reference-build` workflow artifact. For local reproduction, use a desktop Arduino CLI installation with the same pinned core version intended for AP-IDE. The helper script installs the exact requested version, compiles the fixture, checks for a non-empty HEX file, and records the CLI/core versions and SHA-256 digest:

```sh
sh toolchain-tests/uno-r3-smoke/reference-build.sh 1.8.6
```

The example version is illustrative; choose and record the exact version that AP-IDE will target. The script uses the version argument as a constrained token and does not flash a board. Output goes to `reference-output/` by default; pass a second argument to select another output directory.

Manual equivalent:

```sh
arduino-cli core update-index
arduino-cli core install arduino:avr@<PINNED_VERSION>
arduino-cli compile --fqbn arduino:avr:uno --warnings all toolchain-tests/uno-r3-smoke
```

Replace `<PINNED_VERSION>` with the exact tested version; do not treat a floating latest version as reproducible. Record the CLI version, core version, command output, flash/RAM report, and generated HEX SHA-256 in the test report.

## Android acceptance gates

A successful desktop reference build is only the baseline. AP-IDE must not mark the Android build as passed until all of the following are demonstrated on a real ARM64 Android device from a clean app-private toolchain installation:

1. The selected Clang reports AVR target support, and the selected linker can produce an AVR executable.
2. The pinned AVR device headers, runtime/startup objects, and C library are present and resolve without desktop-host paths.
3. AP-IDE's Arduino sketch preprocessing and core build recipe complete for this fixture.
4. The generated firmware is a valid ATmega328P image and its memory report is sensible.
5. Repeated clean builds with identical inputs are explainable and produce equivalent output; any nondeterminism is documented.
6. The app captures bounded compiler output and reports non-zero exit codes, missing tools, and timeouts as failures.
7. The result is compared with the desktop reference for the same board options and core version.

Do not flash a board as part of the compiler smoke test. Upload is a separate milestone requiring its own tested USB/serial workflow and explicit user action.

## Current status

**Desktop reference build is automated in CI; Android compile is not yet implemented or verified.** A passing desktop job verifies the fixture and reference harness only; it is not evidence that AP-IDE can currently compile or upload firmware.

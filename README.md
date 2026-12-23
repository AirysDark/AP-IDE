# AP-IDE

AP-IDE is a native Android Arduino IDE project, designed to run on Android phones such as the Samsung Galaxy Note20.

## Current milestone

The app now has a native sketch editor, Android document-picker support for opening and saving `.ino` files, and a lightweight source sanity check. GitHub Actions is configured to build a debug APK.

**Important:** “Check sketch” is only a basic sanity check; it does not compile C++ or verify board-specific APIs, libraries, or toolchain settings. Actual AVR/ESP32 compilation and uploading are not implemented yet.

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

## Planned milestones

- [x] Native Android starter app and CI APK workflow
- [x] Basic sketch editing and open/save `.ino` through Android's file picker
- [x] Lightweight source sanity checks
- [ ] Better editor features (line numbers, indentation, syntax highlighting)
- [ ] Arduino AVR compilation integration
- [ ] ESP32 toolchain integration compatible with Android
- [ ] USB OTG board detection and upload support
- [ ] Serial monitor and board/library management

## License

License to be selected before public distribution. Review the licenses of all bundled toolchains and libraries before redistributing them.

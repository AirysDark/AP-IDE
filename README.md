# AP-IDE

AP-IDE is a native Android Arduino IDE project, designed to run on Android phones such as the Samsung Galaxy Note20.

## Current milestone

The initial milestone establishes a reproducible Android APK build with GitHub Actions. The starter app is intentionally small; the editor, Arduino build toolchains, board manager, USB upload and serial monitor will be developed incrementally.

## Build an APK

1. Open the **Actions** tab in this repository.
2. Select **Build AP-IDE APK**.
3. Select **Run workflow** on the `main` branch, or push a change to start a build automatically.
4. Open the completed workflow run and download the `AP-IDE-debug-apk` artifact.
5. Extract `app-debug.apk` and install it on your Android device. Android may ask you to allow installs from the app used to open the APK.

Debug APKs are for development and testing, not a signed production release.

## Local build

Requirements: JDK 17, Android SDK Platform 35, and Gradle 8.9.

```sh
gradle assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk`.

## Planned milestones

- [x] Native Android starter app and CI APK workflow
- [ ] Sketch editor with syntax highlighting and project storage
- [ ] Arduino AVR compilation integration
- [ ] ESP32 toolchain integration compatible with Android
- [ ] USB OTG board detection and upload support
- [ ] Serial monitor and board/library management

## License

License to be selected before public distribution. Review the licenses of all bundled toolchains and libraries before redistributing them.

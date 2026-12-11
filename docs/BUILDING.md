# Build and verify

Open the directory containing `settings.gradle` in Android Studio. Select JDK 17 for Gradle and install Android SDK Platform 35, Platform-Tools and Build Tools 34.0.0. The project uses Android Gradle Plugin 8.7.3 and the checksum-pinned Gradle 8.14.8 wrapper. Build dependencies have verification metadata. Install Git and Python 3.9+ on the build machine. Gradle prepares companion assets from three exact Git revisions at build time. The first build fetches public sources into `.gradle/companion-repos/`. Subsequent builds can use that cache offline. Set `BRUCE_CONTENT_REPOS` to the parent of existing clones named pocket-buffer, bruce-arcade and bruce-firmware-themes to build entirely from local Git objects. Every pinned commit must be present. Set `PYTHON` to a Python executable path if needed. The Android runtime uses only platform APIs.

| Release setting | Value |
| --- | --- |
| Application ID | `com.tabgrinder.brucetrigger` |
| Version | `1.0.4` (104), debug `1.0.4-fix1` |
| Android | Minimum API 26, target and compile API 35 |
| Debug application ID | `com.tabgrinder.brucetrigger.debug` |

## Compile

From the project root on Windows, with Java 17 and Python 3 available on PATH, run the following commands in PowerShell.

```powershell
python tools/test.py
.\gradlew.bat :app:assembleDebug :app:assembleRelease :app:lintDebug :app:lintRelease
```

On Linux or macOS, use `python3 tools/test.py` and `./gradlew` with the same tasks. Point `ANDROID_HOME` to your SDK when building outside Android Studio. The host test runner compiles the production protocol, USB controller and renderer logic, then exercises them using recorded-format inputs and Android USB doubles. Lint writes its results under `app/build/reports/`.

## Verify the package and Android decoders

Run `python3 tools/verify_apk_content.py app/build/outputs/apk/release/app-release-unsigned.apk`. A second argument can supply the parent of three clean pinned checkouts. The verifier compares every packaged install file and license to upstream and checks for extra or missing files. It uses the Git cache by default.

On a connected Android test device run the following from the project root.

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w com.tabgrinder.brucetrigger.debug.test/com.tabgrinder.brucetrigger.ContentInstrumentation
```

The instrumentation uses the installed debug app's assets. The instrumentation checks native records, all 352 menu-to-art mappings, ten clipped paths and the pixel output of the Android view when navigating and disconnecting.

## Sign and verify an APK

A command-line release build produces `app/build/outputs/apk/release/app-release-unsigned.apk`. In Android Studio, choose **Build → Generate Signed App Bundle or APK → APK**, select the existing production key and the **release** variant. Keep signing material outside the repository. Debug builds use a separate application ID.

For a distributed APK, run the following checks with Android Build Tools on PATH. The signing certificate for the public v1.0.2 and the supplied Light v1.0.3 APKs has SHA-256 fingerprint `041ca9035b9e807025a0b12c3f01229800448267d1f17a46ec517cdf4514440b`.

```powershell
apksigner verify --verbose --print-certs BruceTrigger-v1.0.4.apk
zipalign -c 4 BruceTrigger-v1.0.4.apk
Get-FileHash BruceTrigger-v1.0.4.apk -Algorithm SHA256
```

Record the SHA-256 of the production artifact after signing. The supplied reference APK fingerprint is preserved in [Light baseline metadata](BASELINE_LIGHT.json). The certificate fingerprint identifies the signer. The APK hash identifies the exact file.

## Physical acceptance

Use the distributed APK on each target board. Select the default Bruce theme, connect, start the mirror, and compare the highlighted item on both displays. Exercise PREV, NEXT, SELECT and EXIT through a submenu. Return to the main menu, stop the mirror, disconnect and reconnect. Confirm the new session takes input once per press. Record the phone model, Android version, exact board revision, firmware label and APK hash with the result.

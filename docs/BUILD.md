# Building

## GitHub Actions (reproducible)

`.github/workflows/build.yml` runs on every push to `main`, pull requests and manual dispatch: JDK 17
(Temurin), Gradle **8.7** (pinned through `gradle/actions/setup-gradle`), Android SDK 34 on the runner,
then `testDebugUnitTest` and `assembleDebug`. Download the APK from the run's **Artifacts**
(`weblet-debug-apk`). The debug APK is signed with the standard debug key and installs directly
(enable "install unknown apps" for your browser/file manager).

## Locally

Prerequisites: JDK 17, Android SDK platform 34 + build-tools (Android Studio installs them), Gradle 8.7.

```bash
gradle testDebugUnitTest assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Android Studio: *File → Open* the repo root; it generates a Gradle wrapper if you want one
(`gradle wrapper --gradle-version 8.7`). The wrapper jar is intentionally not committed.

## Release builds

`assembleRelease` produces an unsigned, minified APK. Sign it with your own keystore
(`apksigner`) — never commit keystores (they are git-ignored).

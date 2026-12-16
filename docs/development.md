# Development

## Setup and checks

Use JDK 17, Android Studio or Android command-line tools, Android SDK Platform 35, and Build Tools 35.0.0. Node.js 18 or later is only needed to install and test the Git hooks.

```sh
sdkmanager "platforms;android-35" "build-tools;35.0.0"
npm ci
./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The Gradle tasks match the [Android workflow](../.github/workflows/android.yml). The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Unit tests use synthetic data; they do not need a phone or Groq key. A desktop Java or manual APK build does not verify Android’s API surface or lint.

The pre-commit hook checks the staged diff and rejects common credential and artifact patterns. The commit-message hook checks Conventional Commit subjects, for example `fix(android): handle missing Groq key`. Run `npm run test:hooks` after changing the hooks. They are local guardrails, not a substitute for review or CI.

## Update an installed build

Confirm which WristSpan build profile is installed, then build with the **same application ID and signing key**. For a debug install originally built with the optional `wristspanSideBySide` property, pass `-PwristspanSideBySide=true` to Gradle again. Do not change the default application ID or namespace just to install an update. Use the runtime application ID for content-provider authorities.

For an install that used a custom debug keystore, point the build to that existing file through `WATCH_VOICE_KEYSTORE`. If needed, use `WATCH_VOICE_STORE_PASSWORD`, `WATCH_VOICE_KEY_ALIAS`, and `WATCH_VOICE_KEY_PASSWORD` through the local environment, never in the repository.

Before installing, compare the APK’s identity and signing certificate with the installed build. Use `adb install -r` only for a matching, authorized update. Stop on a signature mismatch. Uninstalling or clearing data can erase recordings, shopping items, and settings. See [device verification](verification.md).

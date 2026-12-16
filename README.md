# WristSpan

WristSpan, formerly Watch Voice, is an Android companion for COROS watches. It captures voice recordings, adds shopping items from voice, and syncs Do Not Disturb on supported devices. WristSpan runs alongside the COROS app; it does not replace it.

WristSpan is an unofficial companion. It is not affiliated with or endorsed by COROS.

## Develop

Requirements: JDK 17, Android SDK Platform 35, and Android Studio or the Android command-line tools. On a new machine, run `sdkmanager "platforms;android-35" "build-tools;35.0.0"` and accept the SDK licenses. Open this folder in Android Studio, or from the terminal:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Unit tests use synthesized inputs only. They do not need a phone, a Groq key, or any of your recordings.

### Updating a phone that already runs WristSpan

Keep `dev.watchvoice` and use the same signing key as the installed copy. If the earlier build used the custom debug key, point Gradle to that existing file before building:

```sh
export WATCH_VOICE_KEYSTORE=/absolute/path/to/original/debug.keystore
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

If the key uses non-default credentials, supply `WATCH_VOICE_STORE_PASSWORD`, `WATCH_VOICE_KEY_ALIAS`, and `WATCH_VOICE_KEY_PASSWORD` through your local environment. Never commit signing files, tokens, recordings, or local settings. If Android rejects a signature mismatch, **do not uninstall** the old app to work around it; that would erase its local data.

### Installing WristSpan alongside Watch Voice

Use the opt-in debug package `dev.watchvoice.wristspan` if you want to test the app without replacing the original `dev.watchvoice`. Both installs keep their own recordings, shopping list, and Groq key. Disconnect Watch Voice before connecting WristSpan to avoid duplicate capture. Modes access is also granted separately.

```sh
export WATCH_VOICE_KEYSTORE="$HOME/.android/wristspan-debug.keystore"
./gradlew -PwristspanSideBySide=true :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Generate that local debug key once if it does not exist, and retain it for later updates of the side-by-side app. Do not copy it into this repository.

## Use

1. Keep the watch connected in COROS. In WristSpan, tap the gear to open **Settings → Voice & AI**, then add a Groq API key if it is missing.
2. In **Recordings**, tap **Connect**, then hold the watch's voice button and say, “Shopping, we’re out of oat milk and bananas.”
3. Open **Shopping** to verify both items. Ambiguous, negated, unsupported, or interrupted commands do not change the list.
4. Recordings show whether they added shopping items. Tap the Shopping arrow to jump to the linked items; in Shopping, use Play to hear a voice-added item's original recording.
5. Use **Select** or a recording’s menu to delete recordings. Deletion removes the local recording and transcript, not shopping items or copies shared elsewhere. The clip link then shows that the original is unavailable.

Once you tap **Connect**, WristSpan retries automatically when the watch goes out of range or COROS loses the link. If Bluetooth is off, it waits until you turn it back on. **Disconnect** in the app or notification turns off retries. If Android stops WristSpan, reopen the app to resume; it doesn’t start on its own after reboot or force-stop.

On Android 15+ with an APEX 4, enable **Settings → Do Not Disturb sync** to mirror watch DND and give Pixel quiet mode a short watch DND window. See [setup, polling, and limits](docs/dnd-sync.md).

Audio goes to Groq Whisper. Every non-empty transcript goes to Groq GPT-OSS 20B for action routing; the app validates the decision and performs the supported action locally. Internet is required. The Groq key lives in Android app-private storage. See [architecture and verification](docs/architecture.md).

## License

WristSpan is released under the [MIT License](LICENSE). See [third-party notices](THIRD_PARTY_NOTICES.md) for the bundled Gradle Wrapper.

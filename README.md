# Watch Voice

An Android companion for capturing COROS watch voice recordings and adding items to a shopping list. Watch Voice runs alongside the COROS app; it does not replace it.

Watch Voice is an unofficial companion. It is not affiliated with or endorsed by COROS.

## Develop

Requirements: JDK 17, Android SDK Platform 35, and Android Studio or the Android command-line tools. On a new machine, run `sdkmanager "platforms;android-35" "build-tools;35.0.0"` and accept the SDK licenses. Open this folder in Android Studio, or from the terminal:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Unit tests use synthesized inputs only. They do not need a phone, a Groq key, or any of your recordings.

### Updating a phone that already runs Watch Voice

Keep `dev.watchvoice` and use the same signing key as the installed copy. If the earlier build used the custom debug key, point Gradle to that existing file before building:

```sh
export WATCH_VOICE_KEYSTORE=/absolute/path/to/original/debug.keystore
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

If the key uses non-default credentials, supply `WATCH_VOICE_STORE_PASSWORD`, `WATCH_VOICE_KEY_ALIAS`, and `WATCH_VOICE_KEY_PASSWORD` through your local environment. Never commit signing files, tokens, recordings, or local settings. If Android rejects a signature mismatch, **do not uninstall** the old app to work around it; that would erase its local data.

## Use

1. Keep the watch connected in COROS. In Watch Voice, open **Settings** and enter your Groq key if it isn't already stored.
2. In **Recordings**, tap **Connect**, then hold the watch's voice button and say, “Shopping, we’re out of oat milk and bananas.”
3. Open **Shopping** to verify both items. Ambiguous, negated, unsupported, or interrupted commands do not change the list.
4. Recordings show whether they added shopping items. Tap the Shopping arrow to jump to the linked items; in Shopping, use Play to hear a voice-added item's original recording.
5. Use **Select** or a recording’s menu to delete recordings. Deletion removes the local recording and transcript, not shopping items or copies shared elsewhere. The clip link then shows that the original is unavailable.

Once you tap **Connect**, Watch Voice retries automatically when the watch goes out of range or COROS loses the link. If Bluetooth is off, it waits until you turn it back on. **Disconnect** in the app or notification turns off retries. If Android stops Watch Voice, reopen the app to resume; it doesn’t start on its own after reboot or force-stop.

### Voice reminders

Say “Remind me in 20 minutes to stretch” and look for the entry in **Reminders**. Tap **Reminder set ›** on a recording to jump to its reminder; use **Cancel** in the list to stop a pending reminder. This version supports one explicit delay per recording, from one second to seven days, not dates, clock times, or recurring reminders.

Notifications are delivered by the phone. Enable Watch Voice notifications to receive them. **Allow precise timing** opens Android’s optional Alarms & reminders setting; without it, Android may deliver later. A reminder already scheduled does not need the watch or network to remain connected.

Audio goes to Groq Whisper. Every non-empty transcript goes to Groq GPT-OSS 20B for action routing; the app validates the decision and performs the supported action locally. Internet is required. The Groq key lives in Android app-private storage. See [architecture and verification](docs/architecture.md).

## License

Watch Voice is released under the [MIT License](LICENSE). See [third-party notices](THIRD_PARTY_NOTICES.md) for the bundled Gradle Wrapper.

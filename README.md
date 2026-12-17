# WristSpan

WristSpan is an unofficial Android companion for COROS watches. It captures voice recordings, adds shopping items from voice, and syncs Do Not Disturb on supported devices. It runs alongside the COROS app and is not affiliated with or endorsed by COROS.

## Download APK

Get `WristSpan.apk` from the [latest GitHub release](https://github.com/diode02/coros-watch-voice/releases/latest). Open it on Android 13 or later and allow installation from your browser or file manager if prompted. Future releases can update this public build in place.

The public build installs separately from older Watch Voice and WristSpan debug builds. Those copies are not removed, and their data does not transfer automatically.

## Get started

1. Keep the watch connected in COROS. In WristSpan, open the gear, then **Voice & AI**. Use **Get a Groq API key** to open the Groq Console, then add the key to enable transcription and voice actions. **Check connection** verifies the saved key without sending audio or transcripts. If Groq rejects the key or cannot be reached, WristSpan shows the problem and still saves recordings.
2. In **Settings → Connection**, tap **Connect**, then hold the watch's voice button. Try “Shopping, we’re out of oat milk and bananas.”
3. Open **Shopping** to see the items. Tap a recording’s Shopping arrow to find its items, or use **Play** beside an item to hear the source. Ambiguous, negated, unsupported, or interrupted commands do not change the list.
4. Use **Select** or a recording’s menu to delete recordings. The recording and transcript are deleted, but linked shopping items and previously shared copies remain.

**Inbox** holds every recording, including ones that added shopping items. Search transcripts, open a note to read or copy it, play or share its source audio, and select recordings for deletion. Shopping recordings link to the items they added. Notes without a transcript still have audio. Inbox doesn’t send or schedule anything automatically.

If the watch disconnects, WristSpan retries while Bluetooth is on. **Disconnect** stops retries. If Android stops WristSpan, reopen it to resume; it does not start on its own after reboot or force-stop.

To use DND sync on an APEX 4 with Android 15 or later, open the gear, then **Watch & modes**, enable **Follow watch DND**, and grant **Modes access**. See [setup and limits](docs/dnd-sync.md).

## Data and privacy

Recording, manual shopping, and DND sync do not require Groq. With a configured key and internet access, WristSpan sends audio to Groq Whisper and sends non-empty transcripts to Groq for action routing. The key stays in the app’s private storage. See [architecture](docs/architecture.md).

## Develop

See [Development](docs/development.md) for SDK setup, Git hooks, Gradle checks, and safe installation. [AGENTS.md](AGENTS.md) points coding agents to the relevant documentation.

## License

WristSpan is released under the [MIT License](LICENSE). See [third-party notices](THIRD_PARTY_NOTICES.md) for the bundled Gradle Wrapper.

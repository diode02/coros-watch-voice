# Architecture and verification

One Android application module, `app`, with narrowly scoped Java packages under `dev.watchvoice`:

| Package | Responsibility |
| --- | --- |
| `ui` | Activity, recording library and playback, shopping panel and settings |
| `capture` | Foreground Bluetooth service, watch packet parsing and recording processing |
| `audio` | Ogg/Opus encapsulation and Android PCM/WAV decoding |
| `groq` | Whisper transcription, the action catalog and schema, response validation |
| `storage` | Local recording files, shopping persistence and read-only audio sharing |

The watch sends Bluetooth notifications while COROS remains connected. A dedicated handler thread accepts packets and finalizes recordings. A serialized worker decodes audio, sends it to Groq Whisper, saves the transcript, then sends non-empty text to the Groq action model. File publication and deletion coordinate through a shared lock; network calls happen outside it.

`VoiceAction` defines the action catalog and response schema. To add an action, add its schema and local argument validation there, then add a handler in `RecordingProcessor` and unit tests for invalid output and no-op cases. The model never receives the existing shopping list or executes an action itself. Interrupted recordings may be classified but do not execute actions. Model failures leave the transcript available.

The foreground service owns one local GATT client and one retry/timeout pair on the Bluetooth worker. It closes the client before replacing it and ignores callbacks from stale clients. An established link resets the retry delay. With Bluetooth on, retries back off from two seconds to at most one minute, and only look for a watch that COROS (or the platform) already has connected. When Bluetooth is off, the service waits for the adapter state to change. User choice is persisted on Connect/Disconnect; foreground recovery happens when the user opens the app again if Android has stopped the service.

The app ID, launcher component, audio provider authority, recording filenames and shopping preference keys remain stable for in-place upgrades. Capture behavior depends on the COROS firmware's observed protocol; the app does not send watch control commands. Tasker receives a local event after items are committed.

## Manual device verification

- Install over the previous build with the same signing key. Confirm existing recordings and shopping items still display.
- Connect the watch, make a short recording, and verify playback and sharing.
- Say an explicit shopping request with two items; verify both are added once. A removal request and unrelated speech should not change the list.
- While connected, go out of range or turn Bluetooth off. Check the wait status, then return in range or turn Bluetooth on. Verify COROS reconnects and Watch Voice follows without tapping Connect. Check that Disconnect stops waiting, including after reopening the app.
- Verify the connect/disconnect and notification flows. With internet unavailable, confirm the recording remains accessible and a routing failure does not add anything.
- On a disposable test recording, verify selective and bulk deletion. Do not use personal recordings for destructive tests.

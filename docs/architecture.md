# Architecture

WristSpan has one Android application module, `app`, under the Java namespace `dev.watchvoice`.

| Package | Responsibility |
| --- | --- |
| `ui` | Recordings, playback and sharing, shopping, and Settings |
| `capture` | Foreground Bluetooth connection, packet parsing, recording processing, and DND sync |
| `audio` | Ogg/Opus encapsulation and Android PCM/WAV decoding |
| `groq` | Whisper transcription, the action schema, and response validation |
| `storage` | Local recordings, shopping persistence, and read-only audio sharing |

## Capture and actions

The watch sends Bluetooth notifications while COROS remains connected. A dedicated worker receives voice packets and finalizes Ogg recordings. A serialized processing executor decodes the audio, sends it to Groq Whisper, and saves the transcript before sending non-empty text to the action model. Network requests do not hold the recording file lock. A transcription or routing failure must not discard audio or invent a shopping action.

`VoiceAction` defines supported actions and validates arguments. Add a handler in `RecordingProcessor` and cover invalid output and no-action cases when extending the catalog. The model does not read the existing shopping list or execute actions. Interrupted recordings may be classified but do not perform actions. A committed shopping change can notify Tasker locally.

## Voice Inbox

Voice Inbox is a local view over finalized recordings and their existing transcript files. Inbox shows all finalized recordings, including those that added shopping items; source links let users move from a recording to Shopping. Search, open, copy, and playback do not send new requests or duplicate storage. Deleting a recording removes its audio and transcript but does not delete associated shopping items.

## Connection and data boundaries

`VoiceService` owns the local GATT client and the reconnect and timeout timers. It closes the client before replacing it and ignores stale callbacks. It searches for a watch that the platform already has connected. A successful connection resets the retry delay. With Bluetooth off, the service waits for the adapter state to change. User Connect/Disconnect choice is persisted; if Android stops the service, reopening WristSpan can restore the requested connection.

On supported hardware, [DND sync](dnd-sync.md) uses the **same** GATT client. Voice capture takes priority over initiating DND traffic. Keep protocol operations narrowly matched to the intended service, characteristic, and response.

Preserve package identity, launcher compatibility, data filenames, and preference keys for in-place upgrades. The audio provider is private except for temporary grants when the user explicitly shares a recording. Derive share URIs from the runtime application ID.

See [verification](verification.md) for device checks.

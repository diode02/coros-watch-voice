# Verification

Run the [Gradle and hook checks](development.md#setup-and-checks) relevant to the change. Use a disposable recording or test data on a device and do not install or toggle settings on someone else’s device without their authorization. Record the build, Android version, watch model, and what you actually observed. A passing build is not a hardware result.

## Settings and voice

- Check Recordings, Shopping, Settings, and a dialog in both Android light and dark themes. Run the palette contrast test after changing colors.
- Open Settings from the gear and use both the back arrow and the system Back gesture. Check that controls, section labels, and larger text fit on a small screen.
- Check **Voice & AI** with no key and with a saved key. A saved key is not proof of a successful Groq call. Do not use or log a real key for automated tests.
- Capture, play, and share a test recording. Make an explicit two-item shopping request; check both items appear once with source audio. Negated, unsupported, and interrupted requests must not add anything.
- Test without internet: the audio remains available and a failed request does not change the list. Deleting a disposable clip removes its transcript and link target, not its associated shopping item.

## Voice Inbox

- Open Inbox, search for a word in a note, then clear the search. Check no results and a recording without a transcript.
- Open a note, play its original audio and copy its transcript. Playback should stop when leaving the page.
- A successful shopping command stays in Inbox and links to its items in Shopping. Verify share, single and bulk deletion using disposable recordings. With a search active, **Select results** must not include recordings outside the search.
- Open **Settings → Connection** to connect and disconnect. On first setup, the optional Inbox prompt should open the Connection section and be dismissible.

## DND and reconnect

- Enable or reconnect with watch DND already on: the Pixel should follow the watch without requiring both devices to return to normal. Reconnect with the watch in Daily and the Pixel independently quiet: neither mode should be changed. Verify the decision in Settings.

- With both devices in normal mode and no watch schedule, toggle watch DND on and off while the phone remains locked. Hold DND across at least two screen-off intervals; verify the app’s rule both activates and clears before unlocking.
- Confirm Pixel quiet changes have no effect on the watch by default. Turn on the Advanced option, toggle Pixel DND, and check the next-minute start, cancellation when quiet mode ends, and preservation of an existing schedule. Verify that manually unmuting the Pixel is respected across reconnects. Do not mistake unrelated Android quiet rules for WristSpan’s rule.
- Step out of Bluetooth range and back, or test a Bluetooth off/on cycle with permission. Check app reconnect and quiet-rule cleanup. Check that **Disconnect** stops retries and that revoking Modes access does not crash or initiate new sync.
- Make a new recording with DND sync enabled to check that sharing the connection does not interfere with capture.

# APEX 4 Do Not Disturb sync

Watch Voice 0.11 integrates the COROS Mode Test DND path into the existing foreground Bluetooth connection. Enable it under **Settings → Do Not Disturb sync**, grant Watch Voice **Modes access**, and connect as usual. No separate test app or test buttons are required. Stop the standalone test session first; don't run both sync features at the same time.

- Android 15+ and APEX 4 only. Galaxy or other COROS models are not claimed. Default off.
- Both devices should start in their normal mode. An existing watch DND schedule is left alone. Polls use 15 seconds while the display is on and 60 while it is off by default. Change either interval from Settings.
- Watch manual DND adds or removes only Watch Voice's own quiet rule. Pixel quiet mode can request the previously tested 10-minute watch window from the next whole minute. One window per quiet-mode activation; it does not extend indefinitely or run across midnight. Turning Pixel DND off early asks the watch to disable a confirmed window.
- Watch Sleep and native Pixel Bedtime are not synchronized. The Pixel’s overall notification filter cannot distinguish all quiet modes. An already-enabled Android quiet rule from another source is not owned by the app.
- A connected, enabled, locked-screen session can keep the CPU awake; longer intervals reduce watch requests, not necessarily battery drain proportionally. Voice capture takes priority over initiating DND requests.
- Disable or disconnect normally so the app can clean up; if the link drops or the process is killed, the watch may keep a schedule that can repeat. The protocol does not expose a verified schedule start/end read; the app therefore won't blindly clear a schedule after reconnect. If the app says to check it, check the watch directly.
- Before calling this hardware-verified, test voice/shopping plus both DND directions with screen locked, a full on/off cycle at the 60-second default, reconnect, preservation of a pre-existing watch schedule, and permission revocation.

Protocol constants are based on the separately observed APEX 4 interoperability behavior documented in COROS Mode Test. The integration does not include third-party implementation code.

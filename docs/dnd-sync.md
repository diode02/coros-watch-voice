# Do Not Disturb sync

## Enable sync

With an APEX 4 on Android 15 or later, connect in WristSpan and open **Settings → Watch & modes → Follow watch DND**. Grant **Modes access**. Sync is off by default. On connect or reconnect WristSpan checks the watch first, even if DND is already on. Settings shows the last sync decision. If the watch is in Daily mode and the Pixel is already quiet, WristSpan leaves the Pixel mode alone and does not send that existing quiet state to the watch. Default checks are 15 seconds with the phone screen on and 60 seconds with it off; both can be changed under **Advanced**.

## What sync does

| Direction | Behavior |
| --- | --- |
| Watch → phone | Manual watch DND adds or removes WristSpan’s own Android quiet rule. If the Pixel is unmuted while the watch is still in DND, WristSpan respects that override across reconnects until it sees the watch return to Daily. |
| Phone → watch | Off by default. Enable **Also send phone quiet mode to the watch** under **Advanced**. A new Pixel quiet mode can schedule watch DND at the next whole minute, with no fixed duration. WristSpan cancels its confirmed schedule when Pixel quiet mode ends or this option is switched off. Scheduling only covers the current day; it does not carry across midnight. |

Native watch Sleep and Pixel Bedtime are not synchronized. Android’s overall notification filter does not reliably identify the mode behind it. Android 15 and later create an app-managed rule when WristSpan activates its quiet mode; the built-in DND toggle remains separate. WristSpan does not own another app’s Android quiet rule, and it does not replace an existing watch schedule.

## Connection and cleanup

DND requests share the existing Bluetooth connection and yield to voice recording. A locked-screen session can keep the phone processor awake while connected; slower polling reduces watch requests, not necessarily battery use by the same amount.

Disable sync or use **Disconnect** for normal cleanup. If the connection drops or Android kills the app, a watch schedule may remain configured and repeat. The protocol does not expose a verified schedule start/end read, so WristSpan does not blindly clear a schedule after reconnect. If the app asks you to check the schedule, inspect it on the watch.

See [device verification](verification.md#dnd-and-reconnect) before making hardware compatibility claims.

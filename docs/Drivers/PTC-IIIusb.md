# SCS PTC-IIIusb

For whoever fixes this driver later, with a volunteer's log in hand. Written on 2026-12-23 from the PTC-IIIusb manual, version 4.1. **Nobody has tried it on a real one yet.** Numbers in brackets are sections of that manual.

## What it is and what the driver does

A USB modem for Pactor-I to III, and with an extra part also for Bluetooth. Both give the computer a COM port. It has one DSP, so it is in Pactor or in Packet, never in both.

The driver is the package `modem.ptc3usb`, ID `ptc3usb`, with its files in `config\modems\PTC-IIIusb`. It is a full copy of the PTC-IIe's driver and works the same way: read all 63 settings at the prompt, back them up, set what is in `init.ini`, stay in CRC-Hostmode until disconnect, then put everything back. What each button sends is in the PTC-II control map in [`Modem_Driver_API.md`](../Modem_Driver_API.md). Only this differs:

| Action | Sent |
|---|---|
| Connect | `PT` right after going into Hostmode, before anything else |
| Connect to a modem that is in Hostmode already | `PT` and `JHOST0`, to read the settings. Then as above. While it is on the air, `#DD` instead of that first `PT` |
| FEC at Pactor-III | `#U 30` to `#U 41`. Offered from the start, before connecting too |
| A change in the settings editor while connected | Nothing. It counts from the next connect |
| `PR`, or `@F` with a number, from a macro or the Debug Monitor | Nothing. They would take the modem away from Pactor, so they are refused |
| Disconnect from the Modem menu, program exit | `#DD` if it is on the air, `%L 0` if it is listening, `JHOST0`. At the prompt, each setting that was changed is read, gets the modem's own value, and is read again. After a typed or macro command that may have changed a setting, all 63 are read first |

## What is different from the PTC-IIe's driver

| What | Why | Manual |
|---|---|---|
| Sends `PT`, notes the answer, and goes on whatever it is | Another program may have left the modem in Packet, where it takes no Pactor calls. It isn't undone at disconnect, because Hostmode doesn't say which of the two it was in | 5.5, 10.4.13, 10.4.15 |
| No license. Pactor-III is always offered, and links aren't held at Pactor-II | It comes with the modem | 1.6, 6.46 |
| If `VERSION #` says `#5:N` all the same, links and FEC stop at Pactor-II, with a line in the log | On other models, each Pactor-III link without a license uses up one of a few trial links | 6.105 |
| `TONES` 3 to 5 are quoted from this modem's own manual. The tip for the highest Pactor level names them, and the log has a line when `TONES` is less than 3 | A link only goes to Pactor-III with one of these, and a new modem has 0. The driver sets 4 unless the user chose another | 6.95 |
| 115200 baud is the standard | The USB driver always uses that, whatever a program sets | 6.85 |
| Without a port or an answer, the message asks about the plug, the switch, the USB driver, the port and Bluetooth | The port is only there while the modem is on. Bluetooth stays off if the USB cable was plugged in when the modem was switched on | 3.2, 3.3, 14.1 |
| `BELL`, `CWMONI` and `BRIGHTN` aren't in the editor, only in the backups | They have no function in this modem | 6.11, 6.16, 6.28 |
| `CHOBELL` is called "Bell character at a changeover" | The modem has no beeper, it only sends the character | 6.18 |
| A change in the editor never counts at once | The owner's rule: only once a test has proven that Hostmode really changes the setting ([`PTC_Settings_Plan.md`](../PTC_Settings_Plan.md)). `SHOWN_IN_HOSTMODE` in `Parameters` is the switch. See "The proof" below | |
| It leaves Hostmode first, then looks at what it had changed, and only then puts the settings back | Hostmode says OK to everything, so only the prompt shows whether a change there worked | |
| What a crash left on the modem stays in `settings-backup-restore` until the modem has its own back. There is no such file when nothing is changed | A connect that is cancelled or fails must not forget it | |
| A `%` in front of a callsign is taken off when a link starts | This modem takes robust calls, which are dialled with `%`. A PTC-IIe without a license can't | 6.22.2, 6.23 |
| After a command without an answer, the next one is marked as new | The modem could have taken the first, and would take the next for a repeat | 10.9.4 |
| It waits 500 ms for the status at the prompt, not 300 | Bluetooth is slower | 10.9.1 |
| `ptc2-restore.txt`, from an old build, is left alone | It belongs to a PTC-II or a PTC-IIe | |

Compared and found the same: Hostmode's packets and status bytes, the commands for calls, links and FEC, the audio levels (30 to 3000 mV), and the limits and factory values of everything in the editor but `TONES`. `REMOTE` can also be 2 (6.80), and goes back like any other value.

## Not certain until a real one is tried

`python src/test/tools/read_modem_log.py LOG` turns the bytes of a log into words, and those are quoted here. "The two we tried" are a PTC-II and a PTC-IIe, with firmware 4.0 and 4.1r and no license.

| Assumed | If that is wrong | In the log |
|---|---|---|
| Commands from the main menu work in Hostmode with `#` in front. No manual mentions that, but the two we tried take them | The modem says OK and does nothing. FEC: "didn't start sending FEC". Cancel and Abort don't stop it. The audio levels and the highest level stay the modem's own | See "The proof". Or no `Pactor FEC` after `command #U 1` |
| `PT` is answered within 7 s, and does no harm when it is in Pactor already | It goes on without. A modem in Packet then hears no calls | `Told to switch to Pactor (PT)`, with the answer |
| `PT` works on any channel, and in Packet the status doesn't look busy | It stays in Packet | An answer that isn't OK, or `Not told to switch to Pactor` |
| After `PT` and `JHOST0` it is at `cmd:`, not at `pac:` | It gets `QUIT`, which brought a real PTC-IIe back to `cmd:`. If that doesn't work here, connecting fails, and the user is told to switch it off and on. If that happens at disconnect, the modem gets its own settings back only at the next connect | `The modem is in its Packet menu`, and after a failure `No prompt, but: pac:` |
| `VERSION #` says `#0:L` and `#5:V` | With another letter the user is asked first, or told which modem to pick. With `#5:N`, Pactor-II is the highest | The first command after the prompt, and `no license for Pactor-III` |
| Its answers at the prompt look like those of the two we tried, also for the settings that do nothing | That setting is asked for three times, then left alone: not in the backup, and never changed | `not understood, so asked again` |
| The speed of the port doesn't matter | No answer at any other speed than 115200 | `baudRate=` in the first lines, then `typed` without `shows` |
| Only the Pactor channel answers `%T`, and it does so in Packet too | "has no Pactor channel in Hostmode" | No line `Pactor is on channel` |
| It answers a few seconds after it is switched on | The first try fails, the next one works | `typed` without `shows` |
| Bluetooth works like USB, only slower | Commands are sent again, up to 5 times 1.5 s. Then the connection counts as lost | `No good answer on channel` |
| A call shows as status `8F`. The manual doesn't mention that | The program says after 6 s that the call failed, while the modem goes on calling | Another `status` after `command C` and the callsign |
| While it listens and hears nothing, the status is `E7`, as on a real PTC-II and PTC-IIe | The chip in the FEC window says STANDBY, not LISTENING | The status with Listen on and a quiet channel |
| It says `CONNECTED to` and `DISCONNECTED fm` with the callsign, on the Pactor channel | No window opens for a link, or it ends 2 s late | `Link news:` with other words, or none |
| A robust call is announced like any other, or with `%` | The callsign in the window is wrong | `Link news:` |
| With the same `TONES` from 3 to 5, two of these link at Pactor-III | They stay at Pactor-II | `level 2` during the link |
| The callsign stays on the Pactor channel after a link. The manual says that channel 0's is used then (10.4.5), but the two we tried kept it | The next call goes out with another callsign | Send `I` from the Debug Monitor after a link |
| `CHOBELL` 1, as in a new modem, puts no bell character into the text in Hostmode. The two we tried had it at 0 | An odd character in the chat at each changeover. `CHOBELL` 0 in the editor stops it | `\x07` in a `text` from the modem |
| It says nothing in Hostmode about calls between others, so the Connect list is hidden | Something is left out that could be shown | `CONNECT-FRAME` in anything from the modem |
| Its own scanner is off (13.14), and `TNC` isn't 2, which has another prompt (6.94) | The radio changes frequency by itself. With `TNC` 2, connecting may fail | Nothing. `No prompt, but: *` |
| With `STATUS` 2, channel 255 lists channel 254 after each change of the status (10.6.1). The two we tried do | It is asked every time, as without it. Nothing else changes | No `The modem says when its status changes` |
| `L` and `%T` count what waits in the modem and what is confirmed, as on a real PTC-II and PTC-IIe | After CHO and Seize at the same moment, the link can come straight back once more. Text is never thrown away, because the numbers have to fit first | `The other station took the link before it was handed over`, and who had the link after the next changeover |

**Switched off.** The manual says that the mailbox and the log are lost then (5.7, 6.51). It doesn't say so of the settings. If they are lost too, the modem has its factory settings each time it is switched on. `init.ini` still works then, but after five connects the last good backup is gone. Compare the settings in two logs with a switch-off between them.

**Not simulated.** The simulated modem in the tests is a PTC-II with this one's letter. It refuses `PT`, and is never in Packet.

**The proof** that `#` commands change settings on this modem is in every log, at the disconnect: `After Hostmode, CMSG is 0, as it was set`. If they do nothing, it says `CMSG is 1, but was set to 0`. A new modem has `CMSG` and `REMOTE` at 1, so both should be there. `MYCALL` and `LISTEN` prove nothing about `#`, because they are set with `I` and `%L`. Neither does a setting from `init.ini`, which was set at the prompt.

Step 8 below shows it for a setting from the editor: `TXDELAY: TX-DELAY: 9` after `command JHOST0`. Once logs have shown it for those too, set `SHOWN_IN_HOSTMODE` in `Parameters` to true, and take the test for it from `Ptc2eDriverTest` (`aChangeWhileConnected`). Then a change in the editor counts at once.

## A first test for a volunteer

No radio until step 10. How to send the logs in is in [`Testing_A_New_Modem.md`](../Testing_A_New_Modem.md).

1. Unplug the radio from the modem.
2. Plug the modem's USB cable into the computer.
3. Switch the modem on.
4. **Settings → Modem:** pick **SCS PTC-IIIusb (untested)**.
5. In the same window, pick its COM port, and save. Device Manager calls it **USB Serial Port**.
6. **Modem → Connect.**
7. In the **Monitor (FEC)** window, type a few words and press **Send FEC**.
8. **Modem → Dev Tools → Debug Monitor…:** type `#TXDELAY 9` and press **Send**.
9. **Modem → Disconnect.**
10. Only if all that worked: with a radio, connect again and call a station you know, at low power.

# SCS PTC-IIusb

For whoever fixes this driver with a volunteer's log in hand. **Nobody has tried it on a real PTC-IIusb yet.**

- Code: `modem.ptc2usb`. Tests: `Ptc2usbPartsTest`, `CrcPacketTest` and `Ptc2usbDriverTest`, against a simulated modem.
- Source: `SCS_Manual_PTC-IIusb_4.0`. The numbers in brackets are its sections.
- What the manual doesn't say is taken from the PTC-II and PTC-IIe, which are proven: [PTC-II_Plan.md](../PTC-II_Plan.md) and [PTC_Settings_Plan.md](../PTC_Settings_Plan.md).

## What it is, and what the driver does

A Pactor-I to III modem with a USB port, and Bluetooth as an option. The computer sees a COM port. Bluetooth only works if the modem was switched on without the USB cable [3.2.1]. It knows the same Pactor commands and the same CRC-Hostmode as the PTC-IIe, and the driver is a copy of the PTC-IIe's. It reads all settings at the modem's prompt, sets what the user wants there, enters Hostmode and stays in it until disconnect. Then the modem gets its own settings back.

Every button sends the same as on a PTC-II (see the control map in [Modem_Driver_API.md](../Modem_Driver_API.md)). Connecting and disconnecting:

| When | Sent |
|---|---|
| Connect, modem at its prompt | A return, `LISTEN`, then `LISTEN 0` if it is on, `LOCK`, then `LOCK 0` if the modem is locked, 63 settings read, the lines of `init.ini` that differ, `JHOST4`, **`PT`**, `%T`, what isn't right already, `I` |
| Connect, modem still in Hostmode | `#DD` if something is on the air, **`PT`**, `%T`, `JHOST0`, then as above |
| Disconnect | `#DD` if something is on the air, `%L 0` if it is listening, `JHOST0`. Then at the prompt: each changed setting is read, gets the modem's own value and is read again. After a typed or macro command that may have changed a setting, all are read. |

Between `JHOST0` and putting back, the log says for each changed setting what Hostmode really did, such as "After Hostmode, CMSG is 0, as it was set".

## What is different from the PTC-IIe's driver

| What | Why | Manual |
|---|---|---|
| `PT` is sent in Hostmode, twice if the modem was found there | The modem has one DSP, so it does Pactor or Packet. If another program left it in Packet, it takes no Pactor calls, and may leave Hostmode for its Packet menu (`pac:`). The answer is only noted. From there `QUIT` brings it back, as it does a real PTC-IIe (2026-12-30). The PTC-IIe has one DSP too, and `QUIT` is all its driver needs. | 5.5, 10.4.13, 10.4.15 |
| A typed `PR` is refused, `PT` is allowed | `PR` switches to Packet | 10.4.13 |
| `PT` isn't sent again at a disconnect | Every connect comes from `cmd:`, where the modem is in Pactor, and nothing that switches it to Packet is let through | 5.5 |
| 115200 baud is standard | Over Bluetooth it is the only speed. Over USB the modem finds the speed when it is switched on. | 3.2, 3.2.1, 6.85 |
| Messages about the port | The port is only there while the modem is plugged in and on, with its driver installed. Windows calls it "USB Serial Port". | 3.2 |
| The setting `TONES` goes to 5 in its own manual | The tip for the highest Pactor level says that Pactor-III needs 3, 4 or 5. A new modem has 0, so the driver sets 4 unless the user chose another. That moves the signal up 200 Hz. | 6.95 |
| FEC with Pactor-III (30 to 41) is in its own manual | Offered with a license, as before | 6.100 |
| A change in the settings editor counts from the next connect | In Hostmode the modem says OK to everything, and nobody has shown yet that this model really changes a setting there. See the table below. | |
| The restore file of the first PTC-II build (`ptc2-restore.txt`) isn't read | It is from another modem | |

The same as on the PTC-IIe, checked in the manual: all 63 commands that are read, the limits and factory values in the settings editor, the audio levels (30 to 3000 mV), the Hostmode commands, the status bytes and the packets.

Left alone on purpose: the GPS channel 249 [10.8], the transceiver channel 253 [10.7] and the `trx:` menu [6.97].

## Not certain until a real one is tried

`read_modem_log.py` in `src/test/tools` makes a log readable.

**Reaching it**

| Assumed | If that is wrong | In the log |
|---|---|---|
| It finds 115200 baud although the first byte it hears is `1E` and not a return. A PTC-II and PTC-IIe did, at 9600. | "No answer" or "Something answered". Setting the speed in the modem helps: `SERBAUD 115200` at its prompt, once, with a terminal program. | After `TX 1E` and `TX 0D`: nothing, or bytes that make no sense |
| It says what it is with the letter E [6.105] | The user is asked whether to go on, or told to pick another modem | `VERSION #: #0:` |
| It shows each setting the way a PTC-II does | That setting is left alone. If it is `MYCALL`, the callsign isn't set. | "not understood, so asked again" |
| USB and Bluetooth don't delay an answer by more than 100 ms or so | An answer is cut short, and asked again. A call that is still running at the prompt isn't noticed. | The same. Or `RX 1E` more than 300 ms after `TX 1E` |
| It is ready a few seconds after it is switched on [14.1] | "No answer" at the first try, fine at the second | No `RX` at all, then a normal log |
| With `STATUS` 2, channel 255 lists channel 254 after each change of the status (10.6.1), as on a PTC-II and PTC-IIe | It is asked every time, as without it. Nothing else changes | No `The modem says when its status changes` |
| `L` and `%T` count what waits in the modem and what is confirmed, as on a real PTC-II and PTC-IIe | After CHO and Seize at the same moment, the link can come straight back once more. Text is never thrown away, because the numbers have to fit first | `The other station took the link before it was handed over`, and who had the link after the next changeover |

**Its settings**

| Assumed | If that is wrong | In the log |
|---|---|---|
| Nothing about what happens when it is switched off. The mailbox and log are lost then [5.7, 6.51], but the technical data have a battery [19]. | The driver works either way. If the settings are lost, a restored backup lasts until the modem is switched off, and after five connects all backups have factory values. | After it was off, everything is at its factory value |
| A new modem's callsign, `SCSPTC` or `*SCSPTC*` [6.62], can be put back | The modem keeps the user's callsign, and `settings-backup-restore` stays. Harmless. | "MYCALL is … and should be …" at the end |
| Over Bluetooth, `SERBAUD` still says "auto" | A backup made then has 115200, and restoring it fixes the speed at that | `SERBAUD:` |

**Hostmode**

| Assumed | If that is wrong | In the log |
|---|---|---|
| Main menu commands work in Hostmode with `#` in front. No manual says so, but a PTC-II and PTC-IIe do it. | The most important one. FEC doesn't start, and an abort does nothing. The modem's own connect text and remote commands stay on. Without a license, Pactor-III links could use up its trial links. | At the end: "After Hostmode, CMSG is 1, but was set to 0". Right would be "as it was set". Also `TXDELAY` after step 9 below, which should be 9. |
| `PT` is accepted on any channel, and does nothing when the modem is in Pactor already | Refused: nothing happens. No answer: connecting takes 7.5 s longer. | "PT, to switch from Packet to Pactor if need be: …" |
| After `JHOST0` it is at `cmd:` | At a disconnect, none of its own settings go back, because that happens at the prompt. The driver types nothing there. The next connect fails until the modem was switched off and on, and then puts them back. | "No prompt, but: pac:", then "weren't all put back" |
| Only the Pactor channel answers `%T` | "No Pactor channel in Hostmode" | No "Pactor is on channel …" |
| It is in Hostmode within 3 s after `JHOST4` | "Didn't go into Hostmode" | No `RX AA AA` after `JHOST4` |
| Its firmware is 4.0 or newer. Older ones may not know `%Q` or `G3`. | "… was refused", or no speed shown | `VERSION #: … #1:` and the refusal |

**On the air**

| Assumed | If that is wrong | In the log |
|---|---|---|
| While it calls, the status is `8F` (standby and sending). The manual doesn't mention it. | "Call failed" after 6 s, though it goes on calling | The bytes after `FE 07 03` while it calls |
| It says `CONNECTED to CALL` and `DISCONNECTED fm CALL` in Hostmode | The window doesn't show the link, or notices its end 2 s late | "Link news: …" |
| It says nothing in Hostmode about stations it hears calling. At its prompt it does [6.49]. | They show as plain text. Then the **Connect** list could be turned on for this modem. | `CONNECT-FRAME` in a text |
| `#DD` ends a call, a link and FEC within 2.5 s | It is sent again, up to 8 times | "Abort: still up" |

**Changes in the editor at once:** set `SHOWN_IN_HOSTMODE` in `Parameters` to true, and take the test for it from `Ptc2eDriverTest` (`aChangeWhileConnected`). The owner's rule is that a real modem has to show it for each setting. A log only shows it for `TXDELAY` and what the driver sets itself, so ask first whether that is enough.

Once all works, let `Ptc2usbModem.tested` return true.

## A first test for a volunteer

Nothing goes on the air. Close other programs that use the modem first.

1. Unplug the radio from the modem.
2. Switch the modem on, with its USB cable plugged in.
3. In **Settings → Modem**, pick **SCS PTC-IIusb** and its COM port.
4. **Modem → Connect.** It can take 10 seconds.
5. In the **Monitor (FEC)** window, send a few words with **Send FEC**. The modem's **Send/PTT** light should come on, and go out by itself.
6. Call `N0CALL` with **Call (ARQ)**, and cancel after 5 seconds.
7. End PactorRATT in the Windows Task Manager, while it is still connected.
8. Start it again and connect.
9. In **Modem → Dev Tools → Debug Monitor…**, type `#TXDELAY 9` as the command and send it.
10. **Modem → Disconnect.** The modem gets its own value back.

Then send us everything in **Modem → Dev Tools → Open modem log folder**, also if something didn't work. Your callsign and the modem's own connect text are in it.

After that, the test with a radio: steps 7 and 8 of [Testing_A_New_Modem.md](../Testing_A_New_Modem.md).

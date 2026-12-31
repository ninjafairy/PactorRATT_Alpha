# SCS PTC-IIex

**Nobody has tried this driver on a real PTC-IIex.** It was written on 2026-12-23 from SCS's manual for it, version 4.0. This page is for whoever fixes it with a volunteer's log in hand. Section numbers are that manual's.

## What it is

An RS-232 modem with one signal processor, which does either Pactor or Packet. The driver is in `modem.ptc2ex`, its ID is `ptc2ex`, and its files and logs are in `config\modems\PTC-IIex`. It began as a full copy of the PTC-IIe's driver, which works on a real PTC-IIe. The two manuals have the same commands and almost the same text.

It uses 9600 baud, 8N1, without flow control. The modem finds the speed itself when it is switched on.

What each button sends is in the PTC-II control map in [Modem_Driver_API.md](../Modem_Driver_API.md). Only this is different:

| Action | Sent |
|---|---|
| Connect | At the prompt: return, `LISTEN`, then `LISTEN 0` if it is on, `LOCK`, then `LOCK 0` if the modem is locked, 63 settings read. After a crash, first everything the last session left behind goes back. Then each of these that isn't right already is set and read back: `MYCALL call` `MYLEVEL n` `PSKAMPL n` `FSKAMPL n` `BOX 0` `REMOTE 0` `CMSG 0` `HCR 0` `PDUPLEX 0` `STATUS 2`, then the lines of `init.ini`, `TONES 4` unless that has another, `ARX 0`, and `MAXERR 254` if the modem has 255. Then `JHOST4`. In Hostmode: `%T` to check the channel, `PT`, `I` |
| Connect, when it is in Hostmode already | `#DD` if it is sending, `V`, `PT` if that says PTC-IIex, `JHOST0`, then as above |
| Disconnect, program exit | `#DD` if it is sending, `%L 0` if it is listening, `JHOST0`. At the prompt, each changed setting is read, set back and read again |
| A change in the settings editor | Nothing. It counts from the next connect |

## What is different from the PTC-IIe's driver

| What | Why | Manual |
|---|---|---|
| Sends `PT` once in Hostmode | Another program can have left it in Packet, and then it takes no Pactor calls. Not undone afterwards, because the modem never shows which it was in | 5.5, 10.4.15 |
| Sets all settings at the prompt, none with `#` in Hostmode | The manual has them only there. Hostmode says OK to everything, and the prompt shows what the modem has | chapter 6, 5.14 |
| A change in the editor never counts at once | The owner's rule: only when a test showed that this modem changes it in Hostmode. When one has, set `SHOWN_IN_HOSTMODE` in `Parameters` to true | |
| What a crash left behind goes back before anything else is set | Otherwise a connect that is cut short could lose the modem's own values | |
| Goes on when no channel answers `%T` | `PTCHN` says where Pactor is too | 6.76 |
| Warns when the modem has another callsign in Hostmode | It would be on the air | 10.4.5 |
| Refuses `PR`, `@F1` and the like, `#OFF`, `#BAKUP`, `#VERIFY` | They take the modem away from Pactor or from the program | 10.4.13, 10.4.22, 6.67, 6.8, 6.104 |
| `TONES` 3 to 5 have this manual's own text. The tip and the log say that Pactor-III needs one of them | The factory value is 0, and with that no link goes to Pactor-III, license or not. The driver sets 4 unless the user chose another | 6.96 |
| Doesn't look at `ptc2-restore.txt` | That file is a PTC-II's | |

The same, and checked: audio levels from 30 to 3000 mV, all other limits and factory values, the FEC modes 1 to 10 and 30 to 41, the status bytes, CRC-Hostmode, and the license (`#5:V` in `VERSION #`).

**Listening to Pactor-III** (6.49.1) needs nothing from the driver: `%L 1` turns it on. The user has to set the radio to the right sideband, nearly always USB, and be within 20 Hz.

## Not certain until a real one is tried

The log has the driver's notes in words, on lines with `--`. "Seen" means seen on a real PTC-II and PTC-IIe.

| Assumed | If that is wrong | What the log shows |
|---|---|---|
| The byte `1E`, sent before the first return, doesn't disturb the search for the speed. Seen. The manual says only odd characters count (3.2) | No prompt at the first try. The message says to connect once more | Nothing, or odd bytes, after the first `TX 0D` |
| It is on, and not set to another speed (`SERBAUD`, 6.86). After `OFF`, the first bytes only wake it up (6.67) | The same message | No `RX` at all. A second log soon after that works means that it was asleep |
| Answers at the prompt look like a PTC-II's, such as `Mycall: >N0CALL<` | That setting is left alone, and a message names it. If it is `MYCALL`, the modem keeps its own callsign | `CMSG not understood, so asked again` |
| `VERSION #` gives the letter `D` (6.105.1) | A question about another modem, or a message that names one | `VERSION #: #0:…` |
| It is in Hostmode within 3 s of `JHOST4` | "Didn't go into Hostmode". The next connect puts the settings back | Nothing after `TX AA AA FF 41 00 47 1D 53` |
| Only the Pactor channel answers `%T`. Seen, but not in the manual | The channel from `PTCHN` is used | `No channel answers %T, …` |
| `PT` is understood on the Pactor channel, changes nothing when it is in Pactor already, and is over in a moment | Connecting goes on, whatever it answers. If loading the processor takes long, a call or FEC right after connecting could fail, and a later one work | `Sent PT, … Answered with code …`, and how long it took |
| After `PT` it is in Pactor. With a Packet link still up, it ignores `PT` (5.5) | Calls fail and nobody can call it. The driver can't see that. Switching the modem off and on helps | `C … was refused`, or the status staying at `87` after `C`. The lamp **CW / PACKET** is lit |
| `V` names the model in Hostmode. Seen on a PTC-II | No `PT` before `JHOST0`. From Packet it could come back at `pac:`. Then it gets `QUIT`, which brought a real PTC-IIe back to `cmd:` | `The modem is in its Packet menu` |
| At `cmd:` the modem is in Pactor and not Packet (5.5) | `PT` is there for that | |
| `I` on the Pactor channel is `MYCALL`. Seen | A needless warning about the callsign | `Set MYCALL to …, and it has that`, but another one after `I` |
| Main menu commands work in Hostmode with `#`. Seen, but not in the manual. FEC (`#U`, `#D`) and stopping (`#DD`) need it | FEC fails with "didn't start sending FEC". A call or link can't be aborted | The status doesn't change after `#U 1`, or stays the same after `#DD` |
| `#` changes settings in Hostmode | Only typed and macro commands use that | After step 8 below, `TXDELAY: TX-DELAY: 9` if it does |
| While it calls, the status is `8F`. Seen, but not in the manual | The call is reported as failed after 6 s, and the modem goes on calling | `callFailed(the modem is in …)` 6 s after `call(…)` |
| It says `CONNECTED to CALL` and `DISCONNECTED fm CALL`. Seen | The window doesn't show the link, or its end only 2 s later | `Link news: …` |
| It stops within 30 s after a call or link, its CW ID included (6.27). Eight characters at the slowest `CWSPEED` take 26 s | "Still busy" at the next call or FEC | How long the status goes on showing `A.` or `8F` |
| A call heard while listening is never mentioned in Hostmode. Seen | The **Connect** list stays hidden though it could work | Text with `CONNECT` in it on the Pactor channel |
| It hears Pactor-III while held at Pactor-II, as it is without a license | No text from Pactor-III stations | Can't be seen. Compare with a licensed one |
| 9600 baud is enough. Seen. The manual recommends 19200 or more (10.8.7) | Slow, and packets sent again | `No good answer on channel …` |
| An APRS beacon (9.6.1) doesn't take the processor away from Pactor. The manual doesn't say | Listening or a link is disturbed every few minutes | Can't be seen. Ask whether the beacon is on |
| With `STATUS` 2, channel 255 lists channel 254 after each change of the status (10.6.1). Seen | It is asked every time, as without it. Nothing else changes | No `The modem says when its status changes` |
| `L` and `%T` count what waits in the modem and what is confirmed, as on a real PTC-II and PTC-IIe | After CHO and Seize at the same moment, the link can come straight back once more. Text is never thrown away, because the numbers have to fit first | `The other station took the link before it was handed over`, and who had the link after the next changeover |

The firmware is taken to be 4.0 or 4.1. The log has it in `VERSION #`, after `#1:`.

## A first test for a volunteer

No radio is needed until step 9. Steps 1 to 8 put nothing on the air.

1. With no radio connected, switch the modem on.
2. Under **Settings → Modem…**, pick **SCS PTC-IIex (untested)** and its COM port, and save.
3. Choose **Modem → Connect**, and say yes. If it fails, choose it once more.
4. Press **Monitor (FEC)**.
5. Type a few words in that window and press **Send FEC**.
6. When it has stopped sending, open **Modem → Dev Tools → Debug Monitor…**.
7. Type `#TXDELAY 9` in its Command box and press **Send**.
8. Choose **Modem → Disconnect**.
9. With the radio connected to the modem, choose **Modem → Connect** again.
10. Call a station that you know.

Then send the newest files from **Modem → Dev Tools → Open modem log folder**. Please also say which lamps on the modem were lit after step 4. **CW / PACKET** should have been dark.

What to look for: after step 3, `Set …, and it has that` for each setting, and the answer to `PT`. After step 5, the status going to `C.` and back. After step 8, `TXDELAY: TX-DELAY: 9`, which shows that `#` changes a setting, and then `Set TXDELAY to …` for the modem's own value.

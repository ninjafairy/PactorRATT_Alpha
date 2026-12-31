# HAL DXP38

Written 2026-12-24 from HAL's Engineering Document E2005 Rev. D of 2006, the serial interface, and the operator's manual of 1999. **Nobody has tried it on a real one yet**, and unlike the SCS modems it has no relative here that was. Package `modem.dxp38`, ID `dxp38`, files in `config\modems\DXP38`. Numbers in brackets are sections of E2005.

## What it is, and what the driver does

An RS-232 modem for CLOVER, RTTY, AMTOR and "P-MODE", HAL's name for Pactor-I. PactorRATT uses only P-MODE. The port always runs at 9600 8N1 and needs a cable with all nine wires.

**The wire.** `$80` and the next byte are a command or a report. `$81` makes the next byte text whatever it is, and everything else is text (2.3). The modem confirms each command by repeating it, or refuses it with `$807F`. It reports by itself when something changes.

**Text is held back in the driver.** Text and commands go through one buffer in the modem, in order. In P-MODE it takes text out only when it can send it, and turns CTS off when 3 characters are waiting (2.4). A command behind text that can't go out would have no effect, not even Abort. So the driver gives the modem 3 characters at a time, only while CTS is on and this end is sending. It opens the port **without** Windows' own flow control, because with it a write waits for CTS, however long that takes, and nothing gets past it. If a command stays without an answer, the driver turns DTR off for 350 ms, HAL's way to empty that buffer (2.2). It also does that when the modem has said nothing for longer than a call can last and text may be in the buffer, before it takes the modem for dead.

| Action | Sent |
|---|---|
| Connect | `$8002` until it answers, up to 6 times. Then `$807B` `$8077` `$8076` `$8078` `$80A0` for the log, `$8006`, `$8084`, `$8083` (P-MODE standby), `$80EC` 2100 2300 (the tones), `$8013` and the callsign, `$8049` `$804D` `$8057` `$80CC` `$80C2`, `$80EE` 0, `$80EB` 2, `$80F5` 80, the lines of `init.ini` (below), `$80DA`, `$8052` (or `$8042` if the user has `CONNECT` off), and `$807D`. Last, `$8058` to see whether it has Listen, and `$8048` `$8083` to turn that off again |
| Disconnect from the Modem menu, program exit | `$8006` if something is going on, `$8042`, `$8048` `$8083` if it listens, `$80DA` `$80DC`, `$80EE` 7, `$80F6` 0, `$80F7` 2, and the standard value for each setting that had another one |
| Listen on, off | `$8058` or `$8048`, then `$8083`. During a link, once that is over |
| Call, long path | `$8019` or `$801A`, and the callsign |
| Cancel a call, Abort, a call or FEC that failed | `$8006`. After a failure up to 3 times, until the lights show that it has stopped. The other station isn't told. Abort drops waiting text first, and empties the modem's buffer if text may be in it |
| Send text | The text, with CR line ends |
| Change over when sent, Canned changeover | The text if any, then `$800C` |
| Change over now! | `$800C`. Text that is still in the driver is dropped |
| Disconnect when sent, Canned disconnect | The text if any, then `$8007` |
| Disconnect now, Disconnect anyway | `$8007`, or `$8088` while IRS. Text in the driver is dropped. If the link is still up after 6 s and this end is IRS, `$8088` |
| Close or exit during a link | The same with the sign-off: while IRS, `$8087` to take the link, the sign-off, `$8007` |
| Seize link | `$8087` |
| FEC and CQ | `$80F6` 0 or 1 for 100 or 200 baud, `$80F7` 2 to 5, `$801C`, the text once it says that it is sending, `$8007` |
| XMIT Inhibit on, off | `$80CA`, `$80DA`. It only blocks PTT. The sound still goes out, so a radio keyed by VOX would transmit |
| Every 5 s | `$807D`, what the lights show |

**What can't be done, and is said:** E2005 has no command to drop text the modem already has. "Change over now!" and "Disconnect now" drop what is in the driver, and the few characters in the modem and the block on the air still go out. If Seize link has to empty the modem's buffer, those few characters are lost, and the notice says so.

**Its settings.** The editor under **Settings → Modem** has 17 that matter in P-MODE, and saves them in `config\modems\DXP38\init.ini`. The modem can't show what it has and forgets all of it when it is switched off, so there is nothing to back up or restore. "Standard" is what E2005 says a DXP38 has, except for the tones and the filter, which are what P-MODE needs.

| Setting | Command | What it can be | Standard |
|---|---|---|---|
| `SPEED` | `$80F0` | 0 to 2: 100 baud, 200 baud, by itself | 2 |
| `MAX UP` | `$80F2` | 1 to 255 | 3 |
| `MAX DOWN` | `$80F4` | 1 to 255 | 6 |
| `MAX TRY` | `$80F3` | 1 to 255 | 2 |
| `MAX ERRORS` | `$80F5` | 10 to 255. Also how long a call goes on, about 1.25 s for each | 80 |
| `MEMORY ARQ` | `$80F8` | 0 to 255 | 30 |
| `HUFFMAN` | `$80D9`, `$80C9` | on, off | on |
| `CS DELAY` | `$80F1` | 0 to 255 ms | 30 |
| `CONTROL DELAY` | `$80E0` | 0 to 255 ms. E2005 names only AMTOR | 50 |
| `TRANSMIT DELAY` | `$80E1` | 0 to 255 ms. The same | 10 |
| `AUDIO DELAY` | `$80E2` | 0 to 255 ms. The same | 2 |
| `TONES` | `$80EC` | Two tones of 300 to 3000 Hz, 200 Hz apart | 2100 2300 |
| `FILTER` | `$80EB` | 0 to 2 | 2 |
| `NORMAL TONES` | `$805B`, `$804B` | on, off | on |
| `FSK OUTPUT` | `$80DB`, `$80CB` | on, off | on |
| `CONNECT` | `$8052`, `$8042` | on, off. Off means that nobody can call | on |
| `+? OVER` | `$80DC`, `$80CC` | on, off. On means that a `+?` in the text hands the link over | off. The modem has it on |

The user has to unlock `TONES`, `FILTER` and `+? OVER` first. Why, and why `ECHO`, `CROSS CODE` and `WRU` are locked: [Settings_Locks_Plan.md](../Settings_Locks_Plan.md#hal-dxp38).

**The receive gain (`$806C`) isn't there on purpose.** It is the one setting the modem writes to its permanent memory, so it couldn't be undone by switching the modem off.

**What stays changed.** The modem can't show its settings, so they get what E2005 says a DXP38 has when it is switched on. One is different on purpose: it doesn't answer calls after disconnect (`$8042`), because it would transmit with nobody there. The callsign, the tones, the filter and the number of tries stay too. All of it is gone once the modem is switched off.

**Never sent, and refused in the Debug Monitor:** resets, the file loader, everything that writes to the modem's memory, AT mode, other port speeds, what transmits in another mode, and `$80EC`, which the driver sets itself. Before the modem has answered `$8002`, nothing with `$8000` in it goes out: in the file loader, that would erase the firmware (appendix B).

## Not certain until a real one is tried

The log is `log-….txt` in the modem's folder. `python src/test/tools/read_modem_log.py` makes it readable, and the words below are its words, or notes of the driver. An end is noticed in three ways: the report, standby, and the lights. So one that is missing costs a few seconds, not the link.

| Assumed | If that is wrong | In the log |
|---|---|---|
| **DTR only empties the modem's buffer.** The text of 2.2 says so, but the table there calls the line "Hardware ABORT signal" | A Seize right after the other station took the link would end it. Abort is fine either way | `DTR off for 350 ms …`, then `LINK FAILED` before the driver sent `abort` |
| **Text waits in the buffer in front of commands** (2.4) | Nothing. If the modem does urgent commands at once, no DTR is needed | `DTR off …: no answer to $8087` never comes |
| It confirms each setting of `init.ini`, and the ranges are as E2005 gives them | A message names the one it didn't take, and the standard stays | `REFUSED $80F2: …` |
| It takes more than 3 characters for each block, as CTS goes on again | Text goes out slowly, mostly idle in between | `text` with 3 characters, once in 1.25 s |
| The computer sees CTS. A USB adapter may tell it late or never | If it is off at connect, text goes by the clock, 6 characters a second, and a notice says so. Later, text waits, and Abort still works | `CTS stays off …`, or `CTS has been off for 10 s …` |
| `$800C` and `$8007` wait for the text in front of them | The end of a text is missing at the other station | The other station's word against `text …`, `over` |
| **It confirms a command with the command alone,** as in example 4.7. Section 3 also speaks of "additional status bytes" | Nothing: if the value or callsign comes back too, the driver takes it as part of the confirmation | `RX 80 EB 80 02` instead of `RX 80 EB` after `TX 80 EB 80 02`. The reading script says "repeated with its value" |
| It may start in CLOVER, and needs `$8084` before P-MODE | If it refuses `$8084`, the driver goes on. Without `$8083` it can't connect | `REFUSED $8083: …` |
| Sending FEC is reported as 14 (table, 3.5) or 12 (example, 4.8) | After 4 s the light for transmitting decides. Without that, the FEC send is stopped, and the program says so | `status SENDING FEC (12)`, or `Sending FEC wasn't reported …` |
| `$8007` ends FEC after the text, and standby is reported then | 30 s after `$8007` the driver sends `$8006` | `This should have ended long ago …` |
| Repeat 2 means sent twice, as the manual says ("sends each character 2 to 5 times") | One copy more | Compare how long the same text takes with 2 and with 4 |
| A link starts with `LINKED TO` and the callsign, then `SENDING END` or `RECEIVING END` | Without the first, the link light opens the window after 5 to 10 s. Without the second, the end that called is taken to be sending after 4 s | `The lights ($807D) say something else …`, `Which end is sending wasn't reported …` |
| A link request may say 4 (P-MODE) or 2, as in example 4.7 | Nothing, it isn't used | `called in P-MODE`, `called in AMTOR` |
| A call nobody answers ends after 80 tries, about 100 s, with `LINK FAILED` or standby | After 130 s the driver ends it | `call`, then the time until `LINK FAILED` or `status standby` |
| With `$80EE` 0 it still answers P-MODE calls (3.4 says that only AMTOR is off) | Nobody can call it. Typing `80EE 8007` helps until the next connect | Nothing at all when someone calls |
| Listen: the manual of 1999 has it, E2005 of 2006 says that it was removed | It is hidden, with one notice. If it is confirmed but does nothing, the window stays empty | `REFUSED $8058: …`, or no `status standby, listening` |
| Listen counts when standby is selected again (`$8083`, 3.1) | | `status standby, listening` should follow |
| Received text and the modem's copy of sent text are told apart by `$8030` and `$8031` (3.7). The copy is off, but the switch can come anyway | Own text would show as the other's, or the other's would be missing | `own text:` with no `received text:` before the other's text |
| `+?` in a text is only text after `$80CC` | If it is refused, the driver writes `+ ?`. If it does nothing, `+?` hands the link over | `REFUSED $80CC`, or `RECEIVING END` right after such a text |
| `ZZZZ` in a text is only text. In HAL's DOS program it ends a link, and E2005 doesn't mention it | Such a text ends the link | `LINK DISCONNECTED` after `text …ZZZZ` |
| All 256 characters go through unchanged, and it adds no line feeds | Letters like é or ü arrive wrong | The other station's word |
| A CR is enough at the end of a line. HAL's own programs send CR and LF | On a station with HAL's program, lines may overwrite each other | The other station's word |
| **2100 and 2300 Hz are P-MODE's tones.** The driver sets them with `$80EC`, because 3.4 has two defaults, 2125/2295 and 2100/2300, without saying when each applies. HAL's DOS program has 2100/2300 for P-MODE (manual, figure 4.10), and Pactor needs a shift of 200 Hz | If the modem refuses the command, it keeps its own tones, and the shift may be 170 Hz: other stations hardly read it. It may also take the four values for commands, and `$8008` is a software reset. So the driver selects P-MODE again, and sets everything else after that | `REFUSED $80EC: …`, perhaps `$8008`, then `The modem may have taken the tones for commands …` |
| The radio takes the tones as sound. If it is keyed by the FSK output instead, its own mark and shift have to be the same | The modem doesn't hear the other station well | Nothing |
| The lights are STBY 20, CALL 10, LINK 08, TX 02 (3.5) | An end that isn't reported is missed. A good link is never ended by them, unless they showed it first | `lights …` against what the front shows |
| A DXP38 calls itself product 3800. That is only in a picture of HAL's program | Only the name on screen is another | `The modem: product …` |
| It is in its normal mode, not AT mode, the file loader or its test menu | "No answer". For AT mode, `AT$Z` in a terminal program brings it back (appendix C) | `fault?` six times without an answer |
| It sends `RESET` when it was switched off and on (2.7) | It has lost the callsign, and calls go out without one | `RESET`, then `connectionLost` |

**A modem that dies during a link** while text is waiting is only noticed after 130 s, because a link in bad conditions looks the same. After Abort it takes 6 s.

## A first test for a volunteer

Steps 1 to 9 put nothing on the air, because no radio is connected.

1. Unplug the radio's cables from the modem. Then switch the modem off and on, so that nothing is left from another program.
2. Under **Settings → Modem…**, pick **HAL DXP38 (untested)** and its COM port, and save.
3. **Modem → Connect**, and answer **Yes**. It should be connected within 10 seconds, and the STBY light should be on.
4. In **Modem → Dev Tools → Debug Monitor…**, type `8077` in the box for commands and press **Send**. A line that starts with `80 77` should come back.
5. Click **Monitor (FEC)**. If a notice said that this DXP38 has no Listen, that is a result too.
6. In that window, type TEST and press **Send FEC**. The TX light should come on for some seconds and go off by itself.
7. Put N0CALL in the **Callsign** box and press **Call (ARQ)**. The CALL light should come on. After 10 seconds press **Abort**, and STBY should come back.
8. Press **Call (ARQ)** again and leave it alone. The CALL light should go off by itself within 2 minutes.
9. **Modem → Disconnect**. Then **Modem → Dev Tools → Open modem log folder**, and send the newest `log-….txt`, whether it all worked or not.
10. Only if it did: connect the radio, chat with someone who knows about the test, let each side take the link once with **Seize link**, disconnect, and send that log too.

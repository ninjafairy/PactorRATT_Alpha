# Which modem settings a user may change

For the settings editor (**Settings → Modem → Edit modem settings…**) of all ten modems.

**Status:** built on 2026-12-29, and tried on both real pairs on 2026-12-29 and 2026-12-30. [All tries passed](Live_Test_Plan.md#results) but `UBIT 17`, and `AAB` waits for the PK-232 with the PTC-II. Settings marked *until tried* are still locked in every build, until the owner says to open them. How to run those: [What has to be tried](#what-has-to-be-tried).

**Done means:** the editor says truthfully for every setting whether it can be changed, and why not. A user can change everything that doesn't break PactorRATT, the risky ones after a warning. For someone who never uses the switch, the modem gets the same commands as before, except for `ARX` and `MAXERR` 255.

## Decided

Answers from the owner, 2026-12-29.

1. **Three kinds.** *Locked:* PactorRATT breaks with another value. *Unlock first:* it may act unexpectedly. *Free:* a preference. PactorRATT can have a default for any of them.
2. **Risky settings that were open before**, such as `TONES`, go behind the switch too. Values that users have already chosen stay in use.
3. **The switch isn't saved.** It is off each time the window opens. A value changed with it is saved, and used at every connect until the user changes it back.
4. **Proof on real modems.** What was locked before is only unlocked after it was tried on the owner's PTC-II with PTC-IIe, and PK-232 with PK-232. The other SCS modems follow the PTC results. The PK-900 and DXP38 go by their manuals.
5. **`BOX` and `REMOTE` can be unlocked completely**, `REMOTE` 2 included. The owner decided that knowing what a linked station can do then, see below.

**PactorRATT breaks** when it can't connect, doesn't notice what the modem does, mixes up or loses text, leaves Pactor, or can't stop the modem from sending.

## In the window

- **The switch:** a checkbox **Unlock risky settings** at the bottom left. Ticking it asks once:

  > **These settings can cause trouble**
  >
  > With another value, PactorRATT or your modem may do things you don't expect. Each setting says what can go wrong. What you change stays in use at every connect until you change it back.
  >
  > **Unlock** / **Cancel**

- **Grey means locked, and nothing else.** Locked rows also have a small lock. A default has normal text: `4 – Pactor-III, 1400/1600 Hz (PactorRATT's default)`. Before, defaults were grey too, so `TONES` 4 looked locked though it wasn't.
- **A risky value the user has changed** stays marked, also when the switch is off.
- **Every row can be opened,** locked or not. It shows the manual's text, what PactorRATT sets, and why it is locked or what can go wrong.
- **Use PactorRATT's** works without the switch, so going back is always possible.

Two texts were wrong and are fixed: `PTCHN`, `TERM`, `TNC`, `ESCCHR` and `SERBAUD` said "set by PactorRATT", but it leaves them as they are. `CWID`, `HEREIS`, `TIME` and `CANLINE` on the PK modems said that PactorRATT sends these characters, but it takes them out of the text.

**In the files:** `init.ini` takes free and risky settings, and a line written by hand needs no switch. A locked one is refused with a message that says why. At each connect the debug log, and the log of an untested modem, name every risky setting the user has changed.

## SCS modems

Seven drivers. The Dragon's editor only has what its manual has, so `HCR`, `BOX`, `REMOTE`, `LOCK`, `TNC` and `SERBAUD` aren't in it.

| Setting | Before | Now | Why |
|---|---|---|---|
| `LOCK` | Locked | Locked | At 1 the modem ignores every other change, and doesn't say so |
| `TNC` | Locked | Locked | At 2 the prompt is `*`, and PactorRATT looks for `cmd:` |
| `SERBAUD` | Locked | Locked | With another speed than the COM port's, the next connect fails |
| `PTCCOMP` (Dragon) | Locked | Locked | The driver only works in the PTC-II compatible mode |
| `ARX` | Not shown, left alone | Locked at 0 | At 1, as in a new modem, an AMTOR call takes the modem out of Pactor. The PK drivers turn `ARXTOR` off for the same reason |
| `PTCHN` `TERM` `STATUS` `ESCCHR` | Locked | Locked, no effect | PactorRATT works with any value, so there is nothing to gain |
| `MYCALL` `MYLEVEL` `LISTEN` | Locked | Set elsewhere | Program settings, Modem settings, and the FEC window |
| `CMSG`, with its text `CTEXT` | Locked, text not shown | Locked until tried, then **Unlock first** | When someone calls, the modem takes the link and sends this text. PactorRATT doesn't show it |
| `HCR` | Locked | Locked until tried, then **Unlock first** | Every empty line you send hands the link over |
| `PDUPLEX`, with `PDTIMER` | Locked, timer not shown | Locked until tried, then **Unlock first** | The modem hands the link over by itself each time it has nothing left to send. It would also take it back, but only for text that it has already, and PactorRATT keeps the text until you have the link |
| `BOX` `REMOTE` | Locked | Locked until tried, then **Unlock first** | See [What a linked station can do](#what-a-linked-station-can-do) |
| `TONES` | Open | **Unlock first** | Below 3, no link goes to Pactor-III. With anything but 4 you are on another audio frequency than most SCS stations |
| `MARK` `SPACE` | Open | **Unlock first** | They only count with `TONES` 2, and have to be 200 Hz apart |
| `PHASE` | Open | **Unlock first** | A wrong clock correction makes links fail |
| `MAXERR` | Open, 30 to 255 | Free, 30 to 254 | See [MAXERR 255](#maxerr-255) |
| Everything else in the editor | Open | Free | `PSKAMPL` `FSKAMPL` `TXDELAY` `CSDELAY` `CONTYPE` `CYCLE` `MAXUP` `MAXDOWN` `MAXTRY` `MAXSUM` `APOWER` `EQUALIZE` `AQRG` `MODE` `RLE` `UMLAUTS` `CWID` `CWSPEED` `CWWEIGHT` `CHOBELL` `BELL` `CWMONI` `BRIGHTN`, and on the Dragon `CONINTEGRITY` `ANOTCH` |

The other 16 settings the driver reads stay out of the editor. Nearly all are for AMTOR, RTTY, the mailbox or typing at the prompt.

### What a linked station can do

With `REMOTE` 1 it puts `//` in front of a command. With `BOX` 1 or 3 it needs no `//`, even when `REMOTE` is 0. From the manuals. `VERSION`, `DIR`, `CSD 9`, `RESET` and `TRX L` were tried on a real link.

| It can | With |
|---|---|
| Read the mailbox, leave messages, and delete those it wrote or that are for it | `REMOTE` 1, or `BOX` 1 or 3 |
| **Restart the modem** (`RESET`). The link ends, and PactorRATT loses the modem until the user connects again. The settings and the mailbox stay | The same |
| Change `CSDELAY`, and clear text that hasn't been sent | The same |
| Send through the Packet port (`GATE`) | The same, on a PTC-II and PTC-IIpro |
| Tune the radio (`TRX`) | `REMOTE` 2, on a PTC-II, PTC-IIpro, PTC-IIusb and PTC-IIIusb |

The warning names all of this. The driver does two things for it:

- After a restart it says that the modem has restarted, and not only that it stopped answering.
- At disconnect it compares all settings with the modem's own, as after a typed command, because the other station may have changed one. After a crash it can't know of such a change.

## PK-232 and PK-900

Nothing that was locked gets unlocked, unless a try shows that it can.

| Setting | Before | Now | Why |
|---|---|---|---|
| `HPOLL` `UBIT 10` `UBIT 11` | Locked | Locked | PactorRATT wouldn't hear what the TNC does, or that a link is up |
| `RECEIVE` `PTOVER` | Locked | Locked | PactorRATT ends a link and hands it over with these characters |
| `CWID` `HEREIS` `TIME` `CANLINE` | Locked | Locked | PactorRATT takes the standard ones out of the text. Another one would get through, and act |
| `ARXTOR` | Locked | Locked | The TNC can leave Pactor for AMTOR |
| `WIDESHFT` | Locked | Locked | Pactor needs a shift of 200 Hz |
| `RADIO` (PK-900) | Locked | Locked | Packets from port 2 would come in between |
| `EAS` `TRACE` | Locked | Locked until tried | Not known what the TNC sends in Pactor. It could show up as the other station's text |
| `WORDOUT` | Locked | Locked, no effect | PactorRATT sends whole lines anyway |
| `MYPTCALL` `ACRDISP` | Locked | Set elsewhere | Program settings, and the wrap columns in Modem settings |
| `MYCALL` | Not shown, left alone | Set elsewhere, since 2026-12-30 | Program settings. Pactor doesn't use it, and packet does |
| `UBIT 17` (PK-232) | Open | Locked | It doesn't make the TNC wait in Pactor: two real ones sent on top of the other station, once so late that PactorRATT took the FEC for over while it was still going out ([what was seen](Live_Test_Plan.md#pk-232-with-pk-232-2026-12-29)). The owner's decision after the try |
| `SQUELCH` (PK-232) | Open | Locked | In Pactor it only counts with `UBIT 17` |
| `UBIT 17` (PK-900) | Open | **Unlock first** | The TNC only starts sending when the channel is clear. With the threshold set wrong it never starts, and PactorRATT can't tell why. Its manual names Pactor for this, the PK-232's doesn't. Nobody has tried it |
| `SQUELCH` (PK-900) | Open | **Unlock first** | It only counts with `UBIT 17`. The wrong way round, the TNC waits while the channel is clear |
| `MODEM` (PK-900) | Open | **Unlock first** | The manual recommends 4 for all Pactor. The others have other tones or another speed |
| `MARK` `SPACE` (PK-900) | Open | **Unlock first** | They only move what is sent, not what is heard |
| `UBIT 0` (PK-900) | Open | **Unlock first** | Signals too weak for the DCD are ignored, so stations can be missed |
| Everything else in the editor | Open | Free | `ADELAY` `AUDELAY` `ARQTMO` `PT200` `UCMD 0` to `UCMD 3` `PTHUFF` `RXREV` `TXREV` `ACRRTTY` `ALFDISP` `ERRCHAR` `UBIT 9` `AAB` `PTROUND` |

`PTHUFF` lost the choices 2 and 3: the manual says that they aren't implemented.

## HAL DXP38

| Setting | Before | Now | Why |
|---|---|---|---|
| `ECHO` | Locked | Locked | The user's own text could show up as the other station's |
| `CROSS CODE` | Locked | Locked | The modem would answer AMTOR calls too |
| `WRU` | Locked | Locked | The modem would answer by itself, with whatever text it has. PactorRATT doesn't set that text |
| `MYCALL` `FEC RATE` `FEC REPEAT` | Locked | Set elsewhere | Program settings, and the FEC window |
| `+? OVER` | Locked | **Unlock first** | `+?` in the text hands the link over. What follows it waits until this end has the link again |
| `CONNECT` | Locked | Free | Off means that nobody can call. An SCS modem has the same in `CONTYPE` 0, which is free |
| `TONES` | Open | **Unlock first** | Other stations are on 2100 and 2300 Hz |
| `FILTER` | Open | **Unlock first** | HAL suggests 2 for P-MODE. A narrower one may hear worse |
| Everything else in the editor | Open | Free | `SPEED` `MAX UP` `MAX DOWN` `MAX TRY` `MAX ERRORS` `MEMORY ARQ` `HUFFMAN` `CS DELAY` `CONTROL DELAY` `TRANSMIT DELAY` `AUDIO DELAY` `NORMAL TONES` `FSK OUTPUT` |

**A bug that `+? OVER` brought up, in every build with a DXP38 so far.** Text that can't go out stays in the modem, and everything PactorRATT asks waits behind it (manual, 2.4). That happens when the other station takes the link in the middle of a text, and with `+? OVER` on at each `+?`, because the end of the line stays. If the other station then kept the link for about two minutes without sending anything, PactorRATT took the modem for dead and dropped the connection. **Fixed:** it now clears that text and asks once more before it gives up. The few characters are lost then. Found with the simulated modem.

## MAXERR 255

**A bug in every build with SCS modems so far (0.0.122), in all seven drivers.** SCS's manuals say that 255 "disables the timeout". So a call that nobody answers would go on for good. After 349 seconds PactorRATT says "no answer" and takes the Cancel button away, because it expects the modem to have stopped. The editor offered 255, and a modem can also have it as its own value. Found in the code and the manual, and shown with the simulated modem.

**Fixed:** at most 254 while connected, also when the modem's own is 255, which it gets back at disconnect. The editor and `init.ini` take 30 to 254.

The other two kinds don't have this. The PK-232's firmware counts down from `ARQTMO` + 1, so 0 should end a call almost at once (read in 7.0, 7.0a and 7.2). The DXP38's driver ends a call that lasts too long.

## What has to be tried

Together with all other open tests, and with one command for each pair: [Live_Test_Plan.md](Live_Test_Plan.md).

Over the audio cable, **no radio on any of them**. Each try sets one thing, makes a link with text both ways, and checks that the modem has its own settings afterwards. Most also send FEC. They print what both stations show, because not everything that is odd fails.

All of them pass on the simulated modems, which proves nothing about real ones. On the test stations the untried settings are open already.

```powershell
.\testStations.ps1 -Port1 COM12 -Port2 COM13 -Cable -Modem ptc2 -Modem2 ptc2e -Only try-*
```

| PTC-II with PTC-IIe | Look at |
|---|---|
| `try-cmsg`: `CMSG` 1 with a `CTEXT` | The caller gets the text. The called station shows the right role, and can hand over |
| `try-hcr`: `HCR` 1, text with an empty line | Which end has the link afterwards, and where the rest of the text is |
| `try-pduplex`: `PDUPLEX` 1 | The buttons follow when the modem changes over by itself |
| `try-remote`, `try-box`: `REMOTE` 1, then `BOX` 1 | `VERSION`, `DIR` and `CSD 9` from the other station, and what the modem answers |
| `try-reset`: `RESET` from the other station | What PactorRATT says, and that it can connect again. `RESET` keeps the settings, the mailbox and the log (manual, 6.83) |
| `try-trx`: `REMOTE` 2, with the PTC-II as station A | `TRX L`, with no radio there |
| `try-tones-2`: `TONES` 2, `MARK` 1700, `SPACE` 1500 | A link. `TONES` 0, 1, 3, 4 and 5 passed on 2026-12-28, both ways round |
| `try-phase`: `PHASE` 5 | A link |
| `try-chobell`: `CHOBELL` 1, as in a new modem | No odd character in the chat. Both PTCs have it at 0, so nobody has seen it |

Then the same with the ports and the modems swapped, so that the PTC-IIe is station A.

`-CheckPtc2` tries the rest on each PTC by itself: a call with `MAXERR` 255 as the modem's own, which has to end by itself after about 6 minutes, and whether Hostmode changes `PDTIMER` and `ARX`. `CTEXT` isn't tried there, because it can be personal. A change of it counts from the next connect. For the PTC-IIe, add `-Modem ptc2e`.

```powershell
.\testStations.ps1 -CheckPtc2 COM12 -NoRadio
```

```powershell
.\testStations.ps1 -Port1 COM12 -Port2 COM13 -Cable -NoBuild -Only try-*
```

| PK-232 with PK-232 | Look at |
|---|---|
| `try-eas`: `EAS` on | Whether the echo comes in the block for echoes, which PactorRATT leaves out, or as received text |
| `try-trace`: `TRACE` on | Whether anything more comes in Pactor |
| `try-ubit17`: `UBIT 17` on, with the channel busy and then clear. Only on a PK-900 now | What PactorRATT shows while the TNC waits, for FEC and for a call. Two PK-232s didn't wait, so there it is locked |
| `try-rxrev`, `try-txrev`, on one end | A link, and FEC. If one fails, it becomes "Unlock first" |
| `try-ptround`: `PTROUND` on | A hears B's FEC right after its own |
| `try-aab`: `AAB` with a Ctrl-E | Whether the TNC answers. Station B has to be a PTC, because the PK drivers take a Ctrl-E out of the text: `-Modem pk232 -Modem2 ptc2` |

**When a try has passed,** the setting comes out of `NOT_TRIED` in `Parameters.java` of all six or seven SCS drivers. `ScsRiskySettingsTest` then has to expect it to be open, and the operator manual has a line that says it is locked for now. `EAS` and `TRACE` go from locked to free or risky in both PK drivers. If a try goes wrong, the setting stays locked, with what was seen as the reason.

## Order of work

1. **`MAXERR` 255.** Done.
2. **The editor:** the three kinds, the switch and its warning, locks and defaults that look different, and the corrected texts. Done.
3. **The drivers:** the sorting, the user's value where the driver only set one itself, `ARX`, and the manuals' text for each setting. Done. Each SCS driver is a full copy, so all of it is there seven times.
4. **Simulated modems:** done. For someone who never uses the switch, all 44 PK-232 scenarios send the same as in the recordings of the real TNCs, both ways round. With the PTCs, all 35 do since the new recordings of 2026-12-30.
5. **The two real pairs.** Done. Opening the settings whose try has passed comes next.
6. **The operator manual and the SCS quick start.** Done.

**Not part of this:** macros, the Debug Monitor and the PK modems' `[COMMANDS]` could send any of these before, and still can.

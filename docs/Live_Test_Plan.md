# Live modem tests that are still open

Every test on real modems that was open on 2026-12-29, from all sessions, in one list. Off the air: two modems on an audio cable, no radio. It takes the place of the open parts of [Test_Plan_Monday.md](Test_Plan_Monday.md), [Test_Plan_PK232_Settings.md](Test_Plan_PK232_Settings.md) and [Settings_Locks_Plan.md](Settings_Locks_Plan.md#what-has-to-be-tried). Those keep the results so far and the background.

**Done means:** each of the three setups ends with `0 failed twice`, what failed once is explained, the notes under "Look at" are filled in, and all modems have their own settings again. Then the build can become the stable one, and the tests [by hand](#later-by-hand) follow.

**Why run everything again:** the last runs on real modems were in the night of 2026-12-28. Since then the drivers have changed:

| Modems | New since the last real run |
|---|---|
| PK-232 | The status check every 15 seconds, and the sorting of settings into locked, unlock first and free |
| PTC-II, PTC-IIe | `TONES` 4 and `ARX` 0 at each connect, at most `MAXERR` 254, a warning when the modem doesn't stop sending, and the same sorting |

## Before you start

- **No radio on any of the modems.** The script transmits without asking. `-NoRadio` is your word for it.
- The laptop on its charger, and nothing heavy running beside the tests.
- The code you want to release, committed. The summary names the commit, and says so when `src` has changes on top of it.
- The ports from Device Manager. `COM12` and `COM13` are examples.

Leave out `-NoBuild` the first time. All unit tests then run before anything goes to a modem, which takes about 7 minutes. Leave the PC alone while it runs, because the windows open, close and take the focus.

A scenario that fails is run once more, and the rest goes on. The end lists what failed twice, and what failed only once. **Look at both:** the false alarm of 2026-12-29 passed the second time. Everything shown is also in `target\teststation\live-…\summary.txt`. `mvn clean` deletes that, so copy what you want to keep.

If a run is stopped, `-From 4` goes on at part 4.

**The script itself has been tried:** on 2026-12-29 every part ran with simulated modems. All passed, except the 6 of 35 PTC scenarios that always differ there ([why](Test_Rig.md#ptc-ii)). Never tried yet, because only real modems can show it: the PTCs' delays set and put back over a real port, and the switch to Packet in part 7 of the PTCs.

## 1. PK-232 with PK-232

The 7.0a on the first port, the 7.2 on the second.

```powershell
.\liveTests.ps1 -Setup pk232 -Port1 COM12 -Port2 COM13 -NoRadio
```

| Part | What | Time, from earlier runs | Look at |
|---|---|---|---|
| 1 | Each by itself: settings, crash, backup | 2 to 3 min | |
| 2 | All 44 scenarios against the recordings, both ways round | 38 min | Any difference. None is expected: the 15-second check only asks with `OP`, which the comparison leaves out |
| 3 | A link of 6 minutes, a long FEC, text left over after a broken link, and TNC → Disconnect while sending | 15 min | These last long enough for the 15-second check to come up. It must not disturb them, and no "doesn't know why" warning may appear |
| 4 | Three scenarios with on-air reports on | 2 min | The TNC gets the same commands |
| 5 | The five `try-…` settings, both ways round | About 12 min | The table below |

| Try | Look at |
|---|---|
| `try-eas` | Whether the TNC's echo comes in the block for echoes, which PactorRATT leaves out, or as received text |
| `try-trace` | Whether anything more comes in Pactor |
| `try-rxrev`, `try-txrev` | A link, and FEC. If one fails, it becomes "Unlock first" |
| `try-ptround` | A hears B's FEC right after its own |

**Known:** about one link in ten timed out in the middle of a long text on 2026-12-28. The cause is in the TNCs or the audio levels, so a `text-long` that passes the second time is no news.

## 2. PTC-II with PTC-IIe

The PTC-II 9902-167 on the first port, the PTC-IIe 0106-1238 on the second. Both 4.1r.

**Before you start:** a PTC that answers `VERSION #` with 2.12 is in its boot loader, and its firmware isn't running. It has a `cmd:` prompt there too, so it looks fine at first.

```powershell
.\liveTests.ps1 -Setup ptc -Port1 COM12 -Port2 COM13 -NoRadio
```

The PTC-II's own `TXDELAY` 31 and `CSDELAY` 30 make normal calls impossible. The script notes what both modems have, sets 4 and 5 after part 1, and puts the old values back at the end, also after a failure.

If the PC or a modem loses power halfway, this puts them back:

```powershell
.\liveTests.ps1 -Setup ptc -Port1 COM12 -Port2 COM13 -PutBack
```

In case that fails too: on 2026-12-28 the PTC-II had 31 and 30, the PTC-IIe 16 and 5.

| Part | What | Time, from earlier runs | Look at |
|---|---|---|---|
| 1 | Each by itself: settings, crash, FEC, calls, and `MAXERR` 255 | 10 min | The call with `MAXERR` 255 has to end by itself, after about 6 minutes |
| 2 | All 35 scenarios against the recordings, both ways round | 22 min | Any difference. None is expected, because both modems have `TONES` 4 and `ARX` 0 of their own |
| 3 | Text left over after a broken link, TNC → Disconnect while sending, and a long FEC. **Never run on a PTC** | Not known | Whether a PTC keeps text for the next station, as both PK-232s did. If so, all seven SCS drivers need the fix that the PK drivers have |
| 4 | `TONES` 0, 1, 3, 4 and 5, and calls right after one that nobody answered | 9 min | The driver now sets `TONES` 4 itself |
| 5 | Three scenarios with on-air reports on | 2 min | The modem gets the same commands |
| 6 | The `try-…` settings, both ways round | Not known | The table below |
| 7 | A PTC-IIe that another program left in Packet | 1 min | Whether it takes a call and can call. If not, its driver needs `PT` at connect, as the PTC-IIex's has. If the PTC-IIe doesn't answer afterwards, switch it off and on, then run `-PutBack` |

| Try | Look at |
|---|---|
| `try-cmsg` | The caller gets the connect text. The called station shows the right role, and can hand over |
| `try-hcr` | Which end has the link after an empty line, and where the rest of the text is |
| `try-pduplex` | The buttons follow when the modem changes over by itself |
| `try-remote`, `try-box` | What the modem answers to `VERSION`, `DIR` and `CSD 9` from the other station |
| `try-reset` | What PactorRATT says when the other station restarts the modem, and that it connects again |
| `try-trx` | `TRX L`, with no radio there. Only with the PTC-II as station A |
| `try-tones-2` | A link on `MARK` 1700 and `SPACE` 1500 |
| `try-phase` | A link with `PHASE` 5 |
| `try-chobell` | No odd character in the chat |

**When a try has passed,** the setting can be opened for users. What to change is at the end of [What has to be tried](Settings_Locks_Plan.md#what-has-to-be-tried).

## 3. PK-232 with PTC-II

These two have never been linked. It needs an audio cable between the PK-232's plug and the PTC's: each one's transmit audio to the other's receive audio, plus ground. Set the levels as for the other two cables. The PK-232 goes on the first port, the PTC-II on the second.

```powershell
.\liveTests.ps1 -Setup mixed -Port1 COM12 -Port2 COM13 -NoRadio
```

**Tones:** a PK-232 is fixed on 2110 and 2310 Hz, and `TONES` 4 puts a PTC on 1400 and 1600 Hz. On the air the dial makes up for that. A cable has no dial, so the test stations give the PTC `TONES` 1 here, which is 2100 and 2300 Hz. With 4, no call would ever be answered.

| Part | What | Look at |
|---|---|---|
| 1 | The first link, text both ways, and the long text | The PK-232 now compresses (`PTHUFF` 1). The PTC-II has to show all 12 lines unharmed. If they are damaged, the default needs another decision. **If this part fails, the script stops**, and the cable or the levels are the first suspects |
| 2 | Links, changeovers, aborts and FEC, both ways round | Both ends always agree on who has the link |
| 3 | `try-aab`: the PTC sends a Ctrl-E | Whether the PK-232 answers with its `AAB` text in Pactor. The manual says so |

There are no times and no recordings for this pair yet.

## Results

| Setup | Date | Commit | Failed twice | Noticed |
|---|---|---|---|---|
| PK-232 with PK-232 | 2026-12-29, 19:23 to 21:00 | `325cd84` | `try-ubit17`, both ways round | [Two findings](#pk-232-with-pk-232-2026-12-29). One is fixed and tried again, and for the other the setting is locked. All 44 scenarios sent the same as in the recordings, both ways round |
| PTC-II with PTC-IIe | Not started. On 2026-12-29 the PTC-IIe was in its boot loader, and showed an error after a reset | | | |
| PK-232 with PTC-II | | | | |

### PK-232 with PK-232, 2026-12-29

Each by itself: 42 of 42 on both. The 7.0a's was repeated at 21:00, because its port couldn't be opened at 19:23. Both checks had started in the same instant, and the script now starts them 5 seconds apart.

**Fixed: a false alarm from the 15-second check.** Station B warned "The TNC may be transmitting … PactorRATT doesn't know why" in two ordinary links, `cho-now` with the 7.2 as B and `emergency-iss` with the 7.0a as B. Both passed the second time, so they aren't in the list of what failed twice.

- A called PK-232 already says that it is in ARQ before it sends its `CONNECTED to` message. In 57 of 62 links that took 1.4 seconds at most. In the other 5 it took 10, because the first blocks failed.
- The check warns when it finds that twice, 15 seconds apart. Here the two were in two different links, with the one before in between.
- With a weak signal the gap could last longer than 15 seconds. Then one ordinary call would be enough. In the retest that happened, with 25 seconds over the cable.
- The PK-900 driver has the same code. Nothing is stopped by the warning, and the links went on.
- **The fix:** the warning comes only when five checks in a row found it, which takes a minute, and each call or link that begins or ends starts the count again. Unit tests replay what the TNCs sent. They failed before the fix, on both drivers.
- **Retest at 22:22, with `a476683`:** 18 ordinary links each way round, all as in the recordings, and no warning. Five checks fell into the gap, all on the 7.0a: two in one slow call, and two in two links right after each other. The old code would have warned both times.

**Locked: `UBIT 17` doesn't make a PK-232 wait in Pactor.** Six tries, three with each TNC, while the other station was sending FEC:

| | What happened |
|---|---|
| FEC | It started 0.1 to 3.7 seconds after the command, where it never takes more than 0.15 without the setting. So the TNC does look at something, but all six went out on top of the other station's FEC, and nobody got them |
| FEC that starts late | PactorRATT waits 3 seconds for the TNC. In the try with 3.7 it took the FEC for over, and showed "not sending" while the TNC sent for 22 seconds |
| A call, tried twice | The TNC said at once that it was calling. One link came 4 seconds after the other station had finished. In the other, the caller got `CONNECTED` while the called station was still sending FEC and knew nothing of a link. It ended with a timeout after a minute |

The PK-232 manual names Morse, Baudot, ASCII and AMTOR for this setting, but not Pactor. The PK-900 manual does name Pactor, and nobody has tried that.

**The owner's decision:** `UBIT 17` is locked on the PK-232, and `SQUELCH` with it, because in Pactor it only counts together with `UBIT 17`. PactorRATT turns both off while it is connected if the TNC has them on. On the PK-900 both stay at "unlock first". `try-ubit17` now only runs on a PK-900.

**The other tries passed, both ways round:**

| Try | What came |
|---|---|
| `try-eas` | The echo comes in the block for echoes (`/`), so nothing is shown twice |
| `try-trace` | Nothing more than without it |
| `try-rxrev`, `try-txrev` | Links and FEC worked with either one on at one end |
| `try-ptround` | Links and FEC worked |

## Later, by hand

The owner decided on 2026-12-29: these come after the build has passed the above and has become the stable one. Still no radio.

**One thing this leaves open until then:** the scripts show that the PK-232's 15-second check disturbs nothing. Only the first two rows below show that it notices a dead TNC.

### Faults

| Do | Expect |
|---|---|
| Switch a PK-232 off while it listens | "TNC connection lost" within about half a minute |
| Switch a modem off during a link. On each of the four | The same, sooner on a PTC. The window says that the link is over |
| Pull a modem's USB cable during a link | The program says so and doesn't hang. After plugging it in, it connects again, and the modem gets its own settings back |
| Pull the audio cable during a link, with text waiting | Both ends notice after a while. After the next link, the old text doesn't arrive |
| Set **Seconds to call before giving up** to 120 on a PK-232, then start a call from the Debug Monitor | After about a minute, one warning that the TNC is on the air and the program doesn't know why. Nothing is stopped. With the usual 60 seconds the call is over before that |
| TNC → Disconnect during a link | It asks first. SEND goes off within a second or two |

### Settings editor

| Do | Expect |
|---|---|
| Open **Edit modem settings…** on each modem | Locked rows have a lock and say why. Defaults aren't grey |
| Tick **Unlock risky settings**, cancel, tick it again and unlock | The warning comes each time. The switch is off when the window is opened again |
| Change **Transmit delay** while idle, then during a link | Idle: it counts at once. Linked: from the next connect |
| **Restore a backup…** after disconnecting | It lists only what differs |
| **TNC → Disconnect**, then **Connect** at once. Again after cancelling a connect halfway | It waits a moment, then connects |
| Close the program while connected, and look in the debug log how long it took from "TNC disconnect requested" to "Left Host Mode" | Under 6 seconds. If it needs more, the TNC keeps PactorRATT's settings until the next connect, and the limit has to go up |
| An old `config.ini` with a line of your own, such as `MP 25` | After the first start the line is in `config\modems\PK-232\init.ini` |

### On-air reports

With a report server on this PC, never the public list.

| Do | Expect |
|---|---|
| Turn the wheel over the frequency for a while | One report, 5 seconds after the last turn |
| Pull the audio cable during a link | `Listening` from both, once each has noticed |
| Switch a modem off, or pull its USB cable, during a link | `QRT` |

### Small leftovers

| Do | Expect | From |
|---|---|---|
| **XMIT Inhibit** on, then double-click a station in the list | A message, and no call | Session of 2026-12-17 |
| **XMIT Inhibit** on, disconnect, connect | It is still on, unless "XMIT enable on launch" is ticked | The same |
| **Log QSO** after a link over the cable, then Cancel | The right callsign, and Begin and End match the link | Session of 2026-12-22 |

## Not on this list

| What | Why |
|---|---|
| PK-900, PTC-IIex, IIpro, IIusb, IIIusb, P4dragon, DXP38 | Nobody here has one. They wait for volunteers' logs ([Testing_A_New_Modem.md](Testing_A_New_Modem.md)) |
| Pactor-III | Needs the licensed PTC-II 9907-309. FEC and a link worked by hand on 2026-12-23, before the driver set `TONES` 4 itself |
| Custom FEC on a patched PK-232 | The owner has proven it and wants no more tests of it |
| Where the tones really are, measured with a spectrum program | Needs the cable's audio on the PC's sound input |
| The launcher's own Java with a TNC connected, and Windows in another language | Open since 0.0.116. The owner left it out on 2026-12-29 |
| The real report server | Belongs to PtR-Launcher |
| Anything with a radio | This list is off the air |

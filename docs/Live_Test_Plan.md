# Live modem tests that are still open

Every test on real modems that was open on 2026-12-29, from all sessions, in one list. Off the air: two modems on an audio cable, no radio. It takes the place of the open parts of [Test_Plan_Monday.md](Test_Plan_Monday.md), [Test_Plan_PK232_Settings.md](Test_Plan_PK232_Settings.md) and [Settings_Locks_Plan.md](Settings_Locks_Plan.md#what-has-to-be-tried). Those keep the results so far and the background.

**Done means:** each of the three setups ends with `0 failed twice` (except `clash` on the PK-232 pair, [which is known](BugsQuirks.md#a-called-station-loses-text-when-the-other-one-takes-the-link)), what failed once is explained, the notes under "Look at" are filled in, and all modems have their own settings again. Then the build can become the stable one, and the tests [by hand](#later-by-hand) follow.

**Why run everything again:** the last runs on real modems were in the night of 2026-12-28. Since then the drivers have changed:

| Modems | New since the last real run |
|---|---|
| PK-232 | The status check every 15 seconds, and the sorting of settings into locked, unlock first and free. Since 2026-12-30, `MYCALL` and `MYPTCALL` are both set at connect and stay after it |
| PTC-II, PTC-IIe | `TONES` 4 and `ARX` 0 at each connect, at most `MAXERR` 254, a warning when the modem doesn't stop sending, and the same sorting. Since 2026-12-30, Listen is off while the settings are read, and a changeover that the other station was faster than is taken out of the modem |

## Before you start

- **No radio on any of the modems.** The script transmits without asking. `-NoRadio` is your word for it.
- The laptop on its charger, and nothing heavy running beside the tests.
- The code you want to release, committed. The summary names the commit, and says so when `src` has changes on top of it.
- The ports from Device Manager. `COM12` and `COM13` are examples.

Leave out `-NoBuild` the first time. All unit tests then run before anything goes to a modem, which takes about 7 minutes. Leave the PC alone while it runs, because the windows open, close and take the focus.

A scenario that fails is run once more, and the rest goes on. The end lists what failed twice, and what failed only once. **Look at both:** the false alarm of 2026-12-29 passed the second time. Everything shown is also in `target\teststation\live-…\summary.txt`. `mvn clean` deletes that, so copy what you want to keep.

If a run is stopped, `-From 4` goes on at part 4.

**The script itself has been tried** with simulated modems on 2026-12-29, and on all three real pairs since.

## 1. PK-232 with PK-232

The 7.0a on the first port, the 7.2 on the second. The port numbers can change: on 2027-01-01 the 7.0a was on COM13 and the 7.2 on COM12.

```powershell
.\liveTests.ps1 -Setup pk232 -Port1 COM12 -Port2 COM13 -NoRadio
```

| Part | What | Time, from earlier runs | Look at |
|---|---|---|---|
| 1 | Each by itself: settings, crash, backup | 2 to 3 min | Since 2026-12-30: `N0AAA-7` and `N0AAA/P` stay in the TNC through all of it, and part 9 puts its own callsigns back |
| 2 | All 44 scenarios against the recordings, both ways round | 38 min | Any difference. None is expected: the seven scenarios that connect or disconnect were recorded again on 2027-01-01 |
| 3 | A link of 6 minutes, a long FEC, text left over after a broken link, and Modem → Disconnect while sending | 15 min | These last long enough for the 15-second check to come up. It must not disturb them, and no "doesn't know why" warning may appear |
| 4 | Three scenarios with on-air reports on | 2 min | The TNC gets the same commands |
| 5 | The five `try-…` settings, both ways round | About 12 min | The table below |
| 6 | A [random mix](Test_Rig.md#a-random-mix) of calls, text, changeovers, FEC and endings, half an hour each way round, then [CHO and Seize at the same moment](Test_Rig.md#a-random-mix) for 15 minutes each way round | 1 h 35 min | Any round that failed. `clash` fails three or four times per run, and that is expected: [a called PK-232 loses text](BugsQuirks.md#a-called-station-loses-text-when-the-other-one-takes-the-link) when the link is taken, which won't be fixed by itself. Look only for a failure of another kind than `B CHO with text … text cut off` |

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

**`CHOBELL` has to be 0 on every PTC, in all live tests.** The owner's rule of 2026-12-30. With 1, the factory setting, the modem beeps at each changeover and sends a BEL character to the PC. The script sets it before the first part, and puts each modem's own value back at the end. Only `try-chobell` turns it on, because that is what it tries. `-Quiet` leaves that one out.

```powershell
.\liveTests.ps1 -Setup ptc -Port1 COM12 -Port2 COM13 -NoRadio
```

The PTC-II's own `TXDELAY` 31 and `CSDELAY` 30 make normal calls impossible. The script notes what both modems have, sets 4 and 5 before the first part, and puts the old values back at the end, also after a failure.

If the PC or a modem loses power halfway, this puts them back:

```powershell
.\liveTests.ps1 -Setup ptc -Port1 COM12 -Port2 COM13 -PutBack
```

In case that fails too: the PTC-II has 31 and 30, the PTC-IIe 4 and 5 since its firmware was loaded again on 2026-12-29.

| Part | What | Time, from earlier runs | Look at |
|---|---|---|---|
| 1 | Each by itself, one after the other: settings, crash, FEC, calls, and `MAXERR` 255 | 20 min | The call with `MAXERR` 255 has to end by itself, after about 6 minutes |
| 2 | All 35 scenarios against the recordings, both ways round | 27 min | Any difference. None is expected while the PTC-IIe has its factory settings, as in the recordings ([which count](Test_Rig.md#ptc-ii)) |
| 3 | Text left over after a broken link, Modem → Disconnect while sending, and a long FEC | 19 min | The next station must not get the old text |
| 4 | `TONES` 0, 1, 3, 4 and 5, and calls right after one that nobody answered | 9 min | The driver now sets `TONES` 4 itself |
| 5 | Three scenarios with on-air reports on | 2 min | The modem gets the same commands |
| 6 | The `try-…` settings, both ways round | 25 min | The table below |
| 7 | A PTC-IIe that another program left in Packet | 1 min | It takes a call and can call. The driver types `QUIT` when it finds the Packet menu. If the PTC-IIe doesn't answer afterwards, switch it off and on, then run `-PutBack` |
| 8 | A [random mix](Test_Rig.md#a-random-mix) of calls, text, changeovers, FEC and endings, half an hour each way round, then CHO and Seize at the same moment for 15 minutes | 1 h 15 min | Any round that failed. `-Seed` makes the same mix again |
| 9 | What was left over on 2026-12-30: the other eleven on-air report scenarios, `text-repeat`, and `clash` with the PTC-IIe as station A | About 45 min | Any report against the format, and how many of the 10 links timed out or had damaged text. All of it passed in the night of 2026-12-31 |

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

Linked for the first time on 2027-01-01. It needs an audio cable between the PK-232's plug and the PTC's: each one's transmit audio to the other's receive audio, plus ground. The PK-232 goes on the first port, the PTC-II on the second.

```powershell
.\liveTests.ps1 -Setup mixed -Port1 COM12 -Port2 COM13 -NoRadio
```

**Cable:** not pin for pin. The PK-232's 5-pin radio plug (J4 or J6) and the PTC-II's 8-pin DIN plug are numbered differently.

| From | To |
|---|---|
| PK-232 pin 2, transmit audio (white) | PTC-II pin 4, audio in (green) |
| PK-232 pin 1, receive audio (green) | PTC-II pin 1, audio out (violet) |
| PK-232 pin 4, ground (brown) | PTC-II pin 2, ground (white) |

Nothing on the PTC-II's pin 3 (PTT) and pin 5 (power). In a cable that joined two PK-232s, the wires already cross, so go by the pin at the PK-232 that stays plugged in.

**Levels,** from both manuals:

| | Sends | Can take |
|---|---|---|
| PK-232 | 5 to 100 mV RMS into 600 ohms (14 to 283 mV peak to peak), set with the AFSK level on the back | At least 200 mV RMS wanted. No maximum given, but its input stage limits |
| PTC-II | 10 to 1000 mV peak to peak with nothing connected, 330 ohms, set with `FSKAMPL` | 10 mV to 1 V peak to peak, and never more than 1 V RMS. 47 kOhm |

Neither can overload the other. The PTC-II's own `FSKAMPL` is 60, or 21 mV RMS. That is far below the 200 mV RMS that the PK-232's manual wants, but it is more than enough on a cable: on 2027-01-01 the PK-232's tuning display showed full deflection, and DCD lit. [Even 10 mV works](#pk-232-with-ptc-ii-2027-01-01), the lowest that the PTC-II has. `PTC_LEVEL` sets another level for a run ([how](Test_Rig.md#ptc-ii)).

**Is the PTC-II's input overloaded?** It doesn't say so in Pactor. In Hostmode's fax reception, `@S` gives 1,024 raw samples from its converter (SCS manual 4.0, 10.4.23), and cut-off peaks would show in those. Not tried.

**Tones:** a PK-232 is fixed on 2110 and 2310 Hz, and `TONES` 4 puts a PTC on 1400 and 1600 Hz. On the air the dial makes up for that. A cable has no dial, so the test stations give the PTC `TONES` 1 here, which is 2100 and 2300 Hz. With 4, no call would ever be answered.

| Part | What | Time | Look at |
|---|---|---|---|
| 1 | The first link, text both ways, and the long text | 2 min | The PK-232 now compresses (`PTHUFF` 1). The PTC-II has to show all 12 lines unharmed. If they are damaged, the default needs another decision. **If this part fails, the script stops**, and the cable or the levels are the first suspects |
| 2 | Links, changeovers, aborts and FEC, both ways round | 17 min | Both ends always agree on who has the link |
| 3 | `try-aab`: the PTC sends a Ctrl-E | 1 min | Whether the PK-232 answers with its `AAB` text in Pactor. The manual says so |
| 4 | A [random mix](Test_Rig.md#a-random-mix), half an hour each way round, then CHO and Seize at the same moment for 15 minutes each way round | 1 h 35 min | Any round that failed. `clash` with the PTC-II as station A is expected to fail: a called PK-232 [loses text](BugsQuirks.md#a-called-station-loses-text-when-the-other-one-takes-the-link) when a PTC takes the link too |

There are no recordings for this pair yet.

## Results

| Setup | Date | Commit | Failed twice | Noticed |
|---|---|---|---|---|
| PK-232 with PK-232 | 2026-12-29, 19:23 to 21:00 | `325cd84` | `try-ubit17`, both ways round | [Two findings](#pk-232-with-pk-232-2026-12-29). One is fixed and tried again, and for the other the setting is locked. All 44 scenarios sent the same as in the recordings, both ways round |
| PK-232 with PK-232 | 2027-01-01, 09:57 to 18:45 | `c940242` (0.0.124), then with the fixes below | `clash`, both ways round | **[Text is lost](#pk-232-with-pk-232-2027-01-01) when the other station takes the link.** A fault of the TNCs that won't be fixed by itself. One small bug in the window and three mistakes in the tests, all fixed. Everything else passed in the end |
| PTC-II with PTC-IIe | 2026-12-30, 01:47 to 07:07 | `307459d` and the fixes below | None that count | [Three bugs](#ptc-ii-with-ptc-iie-2026-12-30), all fixed. All tries passed. With the finished code, all 35 scenarios sent the same as in the recordings |
| PTC-II with PTC-IIe | 2026-12-31, 22:21 to 02:20, and 2027-01-01, 02:28 to 05:04 | `c940242` (0.0.124), then with the fixes below | `clash` with the PTC-IIe as station A, in the first run only | [A mistake in the test, and one small bug](#ptc-ii-with-ptc-iie-2026-12-31), both fixed. Nothing failed in the second run |
| PK-232 with PTC-II | 2027-01-01, 22:07 to 00:55, and 2027-01-02, 01:01 to 01:31 | `c940242` (0.0.124) with the fixes of the day | `clash` with the PTC-II as station A | [Everything else passed](#pk-232-with-ptc-ii-2027-01-01). `clash` is the known fault of the PK-232. One small bug in the window, fixed |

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

### PK-232 with PK-232, 2027-01-01

All six parts, then parts 2, 5 and 6 again with the fixes.

| Part | First run | With the fixes |
|---|---|---|
| 1 | 42 of 42 on both | |
| 2 | The seven expected differences, both ways round. `cho-canned` failed once | 44 of 44, both ways round |
| 3, 4 | Passed | |
| 5 | `try-eas` failed, both ways round. `try-txrev` timed out once | 5 of 5, both ways round |
| 6, random mix | Failed, both ways round | 12 and 14 rounds, 635 lines of text, none failed |
| 6, `clash` | 7.0a as station A only: 3 of 34 failed, both times | 7.0a as A: 3 of 33 and 3 of 34. 7.2 as A: 3 of 33 and 4 of 30 |

**Won't be fixed by itself: a called PK-232 loses text when the other station takes the link.** Decided on 2027-01-01: the planned "as sent" coloring of the transcript covers it. What that needs is in [Bugs and quirks](BugsQuirks.md#a-called-station-loses-text-when-the-other-one-takes-the-link). A TNC has text that it hasn't sent yet, and the other station presses **Seize link**. In `clash`, in all six runs:

| Whose text was cut off | Kept it, and sent it at its next turn | Lost it |
|---|---|---|
| The station that called | 16 | 0 |
| The station that was called | 0 | 19 |

- **It isn't the firmware.** The 7.0a and the 7.2 both lost it when they were the called station, and both kept it when they had called.
- **It isn't a command from PactorRATT.** No `TC` was sent in those cases.
- **Only what was about to go out is lost,** not everything that waits. In the random mix, 8 and 62 characters in a row were missing, and the text went on after that. A third time, two short lines of 79 characters were missing. Short text is lost completely.
- **Nobody notices.** The window of the station that lost it shows the text as sent.
- The random mix doesn't count it as a failure. It allows text to be lost when the link is taken in the middle of it.
- No setting of the TNC for this is in our documents.

**These TNCs don't need the [changeover fix](PTC-II_Plan.md#when-both-stations-change-over-at-once) of the SCS drivers.** The link never went straight back, in about 200 tries.

**Fixed: a line break in the other station's last word.** The window started a new line for its own text at every changeover, also when it had none to send. The end of the other station's text can still come after that, so `KKK` became `K` and `KK` on two lines. Now it starts a new line only when there is text to send. New unit tests in `OnTheAirTest`.

**Three mistakes in the tests, fixed:**

- The random mix looked for each line in one piece. The TNC breaks a line after 71 characters (`ACRRTTY`), mostly in the place of a space. All of the text had arrived. The first correction failed too, because a text pane on Windows gives `\r\n` for a line end.
- `try-eas` expected the TNC's own callsigns back. Since 2026-12-30 they stay in the TNC.
- After the new recordings, `BaselineTest` and `Pk232LinkTest` still looked for the window titles and role names from before 0.0.124.

**Timeouts:** in the first run, 2 links in about 100 timed out without a reason (`try-txrev` and the random mix). Both began with errors and repeats before any command from PactorRATT. It is the known fault of the TNCs or the audio levels.

### PTC-II with PTC-IIe, 2026-12-30

Run without `try-chobell`, and with `CHOBELL` 0 on both. The PTC-IIe had its factory settings, because its firmware had just been loaded again.

| Part | What came |
|---|---|
| 1 | 58 of 58 on both. The call with `MAXERR` 255 ended by itself |
| 2 | 29 of 35 the same as in the recordings of 2026-12-23, both ways round. The other 6 worked, but sent something else at connect, disconnect or the first call. All of it comes from the first fix below and from the PTC-IIe's factory settings, so there are [new recordings](Test_Rig.md#ptc-ii) |
| 3 | Passed. No PTC keeps text for the next station, so the SCS drivers don't need the PK drivers' fix. Modem → Disconnect stops a call or FEC first |
| 4, 5 | Passed. `TONES` 0, 1, 3, 4 and 5, and all reports in the right format |
| 6 | All passed, both ways round. The table below |
| 7 | Failed at first, passes with the second fix below |
| 8 | One of 41 rounds failed, because of the third bug below. The same mix passes since the fix |

**Fixed: what the modem hears was taken for its settings.** With `LISTEN` 1, as in a new modem, a PTC shows what it hears of other stations at its prompt too, right in the middle of an answer. When PactorRATT connected while the other PTC was sending, two things could go wrong:

- The connect failed with "didn't come back to its prompt".
- **A number in the text it heard was taken for one of the modem's own settings.** Within two minutes that gave a `TONES` of 12 and a `PHASE` of 599. Such a value would then be in the backup, and PactorRATT could try to put it back at disconnect.

All seven SCS drivers had this. Now Listen is switched off at the prompt before the settings are read, and comes back as nearly the last one at disconnect. A prompt that is hidden behind such text is asked for again.

**Proof on the real modems:** 108 connects and disconnects while the other PTC was calling and sending FEC. All 62 settings were right each time. 42 new unit tests cover it for all seven drivers.

**Fixed: a PTC-IIe left in the Packet menu.** Another program can leave it there. The connect then failed, because the prompt is `pac:` and not `cmd:`. The drivers now type `QUIT` there. After that the PTC-IIe takes calls and can call.

**Fixed: a changeover that came too late handed the link back later.** When one station pressed CHO and the other Seize at nearly the same moment, the CHO could stay in the modem. The next time that station got the link, its modem gave it away at once. All seven SCS drivers had this, and [the plan](PTC-II_Plan.md#when-both-stations-change-over-at-once) says how it is fixed. On the real modems, with the fix:

| Run | What came |
|---|---|
| The random mix that had failed, 15 minutes | 12 of 12 rounds. The fix had to act 4 times |
| `clash`, 15 minutes | 40 of 40. The fix had to act 8 times |
| All 35 scenarios, PTC-II as station A | The same as in the recordings |
| The 10 link scenarios, PTC-IIe as station A | The same as in the recordings |
| 9 minutes of clashes with the old code at the PTC-IIe | The new end was never stuck. 3 of 44 times the old end handed the link straight back |

**Not seen on real modems yet:** the second half of the fix, which hands over again when the link comes back so fast that the status never shows it. It came up 3 times in a test before the fix, where the second `%Q` was sent by hand and worked. Since then it hasn't happened again, so only the simulated modems prove that the program does it by itself.

**Not done, because the modems had to go:** `clash` with the PTC-IIe as station A, `text-repeat`, the reports that last ran on a PTC on 2026-12-28, before these fixes (`on-air-listening`, `-frequency`, `-cq`, `-status`, `-link`, `-qrt`, `-exit-linked`, `-settings`, `-server-down`, `five-minutes-link` and `five-minutes-cq`), and a longer random mix. All but the longer mix are part 9 of the script since 2026-12-31, and [passed that night](#ptc-ii-with-ptc-iie-2026-12-31).

| Try | What came |
|---|---|
| `try-cmsg` | The caller gets both lines of the connect text. Then the called station has the link, both ends show it, and it hands over as usual |
| `try-hcr` | The link changes over at the empty line. The rest of the text stays, and goes out at the next turn |
| `try-pduplex` | The buttons follow |
| `try-remote`, `try-box` | The modem answers `VERSION`, `DIR` and `CSD 9` by itself, and all of it shows at the other station. The PTC-IIe only shows its value for `CSD 9`, and doesn't change it. With `BOX` it asks `next?` after each |
| `try-reset` | "The connection to the modem was lost: the PTC-II has restarted. The station you were linked with may have done that. Connect again." Connecting again works |
| `try-trx` | `TRX L` lists no channels. Only with the PTC-II as station A |
| `try-tones-2`, `try-phase` | Links and FEC worked |
| `try-chobell` | No odd character in the chat, with the PTC-II as station A, in an earlier run that night. Not run with the PTC-IIe as station A, because the owner wanted no more tests with the bell that night |

### PTC-II with PTC-IIe, 2026-12-31

All nine parts with 0.0.124 and `-Quiet`, so without `try-chobell`: 123 passed, 1 failed twice, and nothing failed only once.

| Part | What came |
|---|---|
| 1 | 58 of 58 on both. The call with `MAXERR` 255 ended by itself |
| 2 | All 35 the same as in the recordings, both ways round |
| 3, 4, 5, 7 | Passed |
| 6 | All tries passed, both ways round, with the same results as on 2026-12-30 |
| 8 | The random mix: 25 and 23 rounds, none failed. `clash` with the PTC-II as station A: 40 of 40 |
| 9 | The eleven on-air report scenarios passed, 77 reports, none against the format. `text-repeat`: 10 of 10 links with every line whole, 20 seconds each. `clash` with the PTC-IIe as station A failed twice, 2 of 36 both times |

**Fixed: a mistake in the `clash` test.** In both runs the link was slow, and **Seize link** cut the text in the middle of a line. All of it arrived, but the window starts a new line for what its own station sends, so the line was in two parts. The test only looked for it on one line. Now it leaves the line breaks out.

**Fixed: the driver could count confirmed text too early.** Found in the recordings of the failed `clash`. No text was lost, but it could have been, in all seven SCS drivers. [The plan](PTC-II_Plan.md#when-both-stations-change-over-at-once) says how. A new unit test failed on all seven before the fix.

**The second run, with both fixes:** all 1,468 unit tests, then parts 2, 8 and 9. 86 passed, and nothing failed, not even once.

| Part | What came |
|---|---|
| 2 | All 35 the same as in the recordings, both ways round |
| 8 | The random mix: 23 and 28 rounds, none failed. `clash` with the PTC-II as station A: 40 of 40 |
| 9 | All reports passed, 78 of them, none against the format. `text-repeat` 10 of 10. `clash` with the PTC-IIe as station A: 40 of 40 |

| In the recordings of the random mix and `clash` | Without the fix | With it |
|---|---|---|
| The buffer was empty while the rest of the text was still on its way | 12 times | 4 times |
| The driver noted a wrong count then | 12 times | Never |

**Not seen in the second run:** a line cut in the middle, because the link was never that slow. So the corrected test hasn't met that case on real modems yet.

**Still open on this pair:** `try-chobell` with the PTC-IIe as station A, which beeps.

### PK-232 with PTC-II, 2027-01-01

On an audio cable, without a radio, with `CHOBELL` 0, and with the PTC-II at its own 60 mV.

| Part | What came |
|---|---|
| 1 | 3 of 3. The PTC-II showed all 12 lines of the compressed long text unharmed, so `PTHUFF` 1 can stay the default |
| 2 | 23 of 23, both ways round |
| 3 | The PK-232 answers a Ctrl-E with its `AAB` text, also in Pactor. The PTC-II's window shows it in the chat |
| 4, random mix | PK-232 as station A: 17 rounds, none failed. PTC-II as station A: 1 of 17 rounds failed, because of the bug below. Another mix after that, 19 rounds: none failed |
| 4, `clash` | PK-232 as station A: 40 of 40. PTC-II as station A: 2 of 33 and 1 of 37 failed |

**`clash` failed for the known reason:** a called PK-232 loses text when the other station takes the link. [It won't be fixed by itself](BugsQuirks.md#a-called-station-loses-text-when-the-other-one-takes-the-link). In the three runs:

| Whose text was cut off | Kept it | Lost it |
|---|---|---|
| PK-232 that had called | 2 | 0 |
| PK-232 that was called | 0 | 3 |
| PTC-II, called or calling | 9 | 0 |

**Fixed: waiting text was shown in the middle of the other station's line.** A PK-232 reports the changeover up to a quarter of a second before the end of the other station's text. That was so in 17 of about 1,400 changeovers, and never with a PTC. If own text was waiting then, the window showed it first, and the last word of the other station after it. All of the text had arrived. Now that end goes ahead of the own text, for one second after a changeover. Two new unit tests in `OnTheAirTest`.

With the fix, the same mix ran again for 20 minutes: 14 rounds, none failed. Text came late twice while own text was waiting, and both times it was shown in the right place.

**The PTC-II's level:** `text-both-ways` and `text-long` with `FSKAMPL` 30, 15 and 10. All passed, without an error or a repeat at the PK-232, and as fast as with 60. 10 is the lowest that the PTC-II has, so on this cable no level is too low.

## Later, by hand

The owner decided on 2026-12-29: these come after the build has passed the above and has become the stable one. Still no radio.

**One thing this leaves open until then:** the scripts show that the PK-232's 15-second check disturbs nothing. Only the first two rows below show that it notices a dead TNC.

### Faults

| Do | Expect |
|---|---|
| Switch a PK-232 off while it listens | "Modem connection lost" within about half a minute |
| Switch a modem off during a link. On each of the four | The same, sooner on a PTC. The window says that the link is over |
| Pull a modem's USB cable during a link | The program says so and doesn't hang. After plugging it in, it connects again, and the modem gets its own settings back |
| Pull the audio cable during a link, with text waiting | Both ends notice after a while. After the next link, the old text doesn't arrive |
| Set **Seconds to call before giving up** to 120 on a PK-232, then start a call from the Debug Monitor | After about a minute, one warning that the TNC is on the air and the program doesn't know why. Nothing is stopped. With the usual 60 seconds the call is over before that |
| Modem → Disconnect during a link | It asks first. SEND goes off within a second or two |

### Your two callsigns

New on 2026-12-30, and only tried on simulated TNCs. On a PK-232, with a terminal program for the last column. Put your own callsigns back afterwards, by connecting with them.

| Do | Expect | At `cmd:` after disconnecting |
|---|---|---|
| Start in a new folder | A window asks for the callsign. While you type `N0AAA-7`, Pactor Callsign shows `N0AAA`. Exit closes the program. **Save** opens the settings for the modem, and **Save** there connects | |
| Connect with `N0AAA-7` and `N0AAA` | `N0AAA` at the bottom of the main window, and no message | `MYCALL N0AAA-7`, `MYPTCALL N0AAA` |
| Pactor Callsign `N0AAA/ZL`, then a link, then **Log QSO** | The other station shows all 8 characters. DXKeeper gets `N0AAA` | `MYPTCALL N0AAA/ZL` |
| `MYMAIL N0AAA-7` in the terminal, then connect with Callsign `N0AAA-7`. Put `MYMAIL` back afterwards | Not known. If the TNC refuses it: "Callsign not set", and the connect goes on | |
| Leave Callsign empty, and connect | No message | `MYCALL` as before |
| `N0AAA/N0AAA` as Callsign, and **Save** | A message, and nothing is saved | |

### Settings editor

| Do | Expect |
|---|---|
| Open **Edit modem settings…** on each modem | Locked rows have a lock and say why. Defaults aren't grey |
| Tick **Unlock risky settings**, cancel, tick it again and unlock | The warning comes each time. The switch is off when the window is opened again |
| Change **Transmit delay** while idle, then during a link | Idle: it counts at once. Linked: from the next connect |
| **Restore a backup…** after disconnecting | It lists only what differs |
| **Modem → Disconnect**, then **Connect** at once. Again after cancelling a connect halfway | It waits a moment, then connects |
| Close the program while connected, and look in the debug log how long it took from "TNC disconnect requested" to "Left Host Mode" | Under 6 seconds. If it needs more, the TNC keeps PactorRATT's settings until the next connect, and the limit has to go up |
| An old `config.ini` with a line of your own, such as `MP 25` | After the first start the line is in `config\modems\PK-232\init.ini` |

### On-air reports

With a report server on this PC, never the public list.

| Do | Expect |
|---|---|
| Turn the wheel over the frequency for a while | One report, 5 seconds after the last turn |
| Pull the audio cable during a link | `Listening` from both, once each has noticed |
| Switch a modem off, or pull its USB cable, during a link | `QRT` |

### The new windows

Since the review of 2026-12-31. The simulated runs press the same buttons, so this is only what they can't show.

| Do | Expect |
|---|---|
| **Settings → Modem…**, and open the list of COM ports | Each port has the name that Windows gives it. Intel's management port is only there after **Show all ports**. Every modem you have is there. Nothing can be typed. A modem you plug in now is there when you open the list again |
| Type two lines in the FEC window with Enter between them, then **Send FEC** | Enter only starts a new line. Both lines go out, once |
| A macro with a `>` line in the FEC window | The line lands in Compose. Nothing goes out until **Send FEC** |
| F1 in an ARQ window during a link, then hold it down | The first macro runs once |
| **File → Exit** during a link, then Enter | Nothing ends. Enter is Cancel there |
| Both monitors, if they have another scale | No text is cut off after a window was moved to the other one |

### Small leftovers

| Do | Expect | From |
|---|---|---|
| **XMIT Inhibit** on, then double-click a station in the list | A message, and no call | Session of 2026-12-17 |
| **XMIT Inhibit** on, disconnect, connect | It is still on, unless **Switch XMIT Inhibit off** is ticked under Settings → Modem | The same |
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

# Test plan for Monday, 2026-12-28

> **What is still open is in [Live_Test_Plan.md](Live_Test_Plan.md)** since 2026-12-29. This page has the results of 2026-12-28.

Two pairs, each joined by an audio cable: **PK-232 with PK-232**, and **PTC-II with PTC-IIe**. This is the order of the day. It adds on-air reports to what was planned already, and points to the other lists instead of repeating them.

**Done means:** every scenario passes on both pairs in both directions, on-air reports say the right thing at each step, and all four modems have exactly their own settings afterwards.

## Needed

- **No radio on any of the four modems.** The scripts transmit without asking.
- The laptop on its charger. On battery it goes into standby, and then timing tests fail for no reason.
- PK-232s: 7.0a and 7.2. PTC pair: the PTC-II 9902-167 and the PTC-IIe 0106-1238, both 4.1r.
- The ports, from Device Manager. The commands below have COM12 and COM13 for both pairs, so put in what is there.

## 1. Each modem by itself

PK-232s: part 1 of [Test_Plan_PK232_Settings.md](Test_Plan_PK232_Settings.md).

PTC-II and PTC-IIe:

```powershell
.\testStations.ps1 -CheckPtc2 COM12 -NoRadio
```

```powershell
.\testStations.ps1 -CheckPtc2 COM13 -Modem ptc2e -NoRadio -NoBuild
```

## 2. PK-232 with PK-232

Parts 2, 3 and 4 of [Test_Plan_PK232_Settings.md](Test_Plan_PK232_Settings.md), then "Checks for Monday" in [Red_Team_Report.md](Red_Team_Report.md).

## 3. PTC-II with PTC-IIe

**First, on the PTC-II:** its own `TXDELAY` is 31 and its `CSDELAY` 30, and no normal call works with those. Write down what both modems have, set 4 and 5, and put the old values back at the end of the day.

```powershell
.\testStations.ps1 -Port1 COM12 -Port2 COM13 -Cable -Modem ptc2 -Modem2 ptc2e -NoBuild -Compare src\test\resources\ptc2-baseline
```

```powershell
.\testStations.ps1 -Port1 COM13 -Port2 COM12 -Cable -Modem ptc2e -Modem2 ptc2 -NoBuild -Compare src\test\resources\ptc2-baseline-swapped
```

The recordings are from 2026-12-23. The fixes for findings 24 and 25 came after that, so a difference when a call or FEC is stopped may be the fix. Look at it before calling it an error.

Then the PTC check in [Red_Team_Report.md](Red_Team_Report.md): call a station that isn't there, and press Cancel.

## 4. On-air reports, on both pairs

The stations in parts 2 and 3 have reports off. So those comparisons also show that the new code sends the modems nothing different. Here reports are on and go to a server on this PC, never to the public list.

```powershell
.\testStations.ps1 -Port1 COM12 -Port2 COM13 -Cable -NoBuild -Only on-air*,five-minutes*
```

```powershell
.\testStations.ps1 -Port1 COM12 -Port2 COM13 -Cable -Modem ptc2 -Modem2 ptc2e -NoBuild -Only on-air*,five-minutes*
```

The same with the ports the other way round. Then the few that the rig can't do are left: turning the wheel, the audio cable pulled, and a modem switched off or unplugged during a link.

| Do | Expect |
|---|---|
| Connect both, Listen on | `Listening` from each, 5 seconds later |
| Turn the wheel over the frequency for a while | One report, 5 seconds after the last turn |
| A new **On-air status**, idle and during a link | The new text 5 seconds later, and also in the next `QRT` |
| CQ from each | `CQ` at once, still there when the CQ is over, and `Listening` 5 minutes later |
| Send FEC | No report |
| Call a station that isn't there, and let it time out. Again with Cancel | No report |
| A calls B, then B calls A | `QSO with` the other's callsign from both, 5 seconds later |
| Stay linked for 6 minutes with text both ways | A report after 5 minutes, still `QSO with`, and no text lost |
| End the link each way: Disconnect now, Disc. when finished, Abort, and the audio cable pulled | `Listening` from both, once each has noticed |
| TNC → Disconnect. Again, but connect within 5 seconds | `QRT` 5 seconds later. The second time none, if it connected in time |
| Exit idle, and exit during a link | `QRT` at once. Note how long closing takes, and that the modem still got its settings back |
| Switch a modem off, or pull its USB cable, during a link | `QRT` |
| Stop the server, then link and chat | The chat isn't disturbed, and the debug log has one line for each report |
| Untick the box while connected | `QRT` at once, then nothing more |
| Parts 2 and 3 again with `-WithReports`, at least `call-answered,text-both-ways,fec-cq` | The modem gets the same commands |

### The frequency

With 14000 on the dial:

| Modem | Setting | `cf_khz` | `level` |
|---|---|---|---|
| PK-232 | fixed | 14002.21 | 1 |
| PTC-II, PTC-IIe | `TONES` 0 | 14001.3 | 2 |
| | `TONES` 1 | 14002.2 | 2 |
| | `TONES` 2 | half of `MARK` + `SPACE` on top | 2 |
| | `TONES` 3 | 14001.3 | 2 |
| | `TONES` 4 | 14001.5 | 2 |
| | `TONES` 5 | 14001.7 | 2 |

- `on-air-tones` does this for all but `TONES` 2, and links once with each. 3 to 5 aren't in the PTC-II's manual, so this also shows whether its firmware takes them.
- The level stays at 2, because neither PTC has a Pactor-III license.
- **The tones themselves** are from the manuals. With the cable's audio on the PC's sound input, a spectrum program shows whether the two really are where the table says. This is the only check of `cf_khz` that doesn't rely on a manual.

## 5. At the end

- Put the PTC-II's `TXDELAY` and `CSDELAY` back.
- Connect to each modem once more, and compare its settings with the first list from part 1.
- Make the PK-232's two sets of recordings again, as part 2 of its plan says.

## Results: PTC-II with PTC-IIe, 2026-12-28

Both 4.1r, over the cable, no radio. Each ran as station A once.

| Part | Result |
|---|---|
| 1. Each modem by itself | All passed on both |
| 3. The 35 scenarios against the recordings | All passed, both ways round |
| 4. On-air reports, 13 scenarios | 12 passed both ways round. `on-air-quiet` failed both ways, see below. It passes since the fix. 242 reports, none against the format |
| 5. Settings afterwards | Both modems have their own again: `TXDELAY` and `CSDELAY` 31 and 30 on the PTC-II, 16 and 5 on the PTC-IIe |

**Found: a call right after one that nobody answered goes wrong.** After a failed call the modem sends its Morse ID (`CWID`, 4 2 on both), 3.4 s for N0AAA at `CWSPEED` 100. The program closes the Calling window after 38 s, just as the ID begins.

| The next call comes during the ID | What happens |
|---|---|
| With Listen on all along | "Connect failed ... The PTC-II is still busy". This is what `on-air-quiet` ran into |
| Listen is turned on after the first call | The status then says that the modem is listening, so the driver takes the first call as over. The next one lasts 4 s, not 38 |

Measured on the PTC-II: with `CWID` on, the second call 40 and 41 s after the first began lasted 4.0 and 4.1 s, and one at 43 s was normal. With `CWID` 0 all lasted 38 s. The recordings of 2026-12-23 have it too, so `call-no-answer-listening` passes without showing it: it only looked for "no answer". The time depends on the callsign and `CWSPEED`, so the program has to wait for the modem and not for a fixed time.

**Fixed the same day.** "No answer" now comes when the modem has stopped, and the program's own timer allows 30 s more for the ID. A change of Listen during a call or an ID waits until the modem is quiet, in all seven SCS drivers. Run again on both modems, both ways round: `on-air-quiet` passes, and every call that nobody answered lasted its 38 s, with Listen on and off. `call-no-answer` and `call-no-answer-listening` now fail if one is shorter than 30 s. `call-incoming` was recorded again in both sets: Listen is turned off during the ID before it, so `%L 0` now goes out in the link that follows, which isn't disturbed.

**Later that day, with `STATUS 2`** (all seven SCS drivers set it now, and read the status when the modem lists a change and once a second): both modems by themselves, and all 35 scenarios both ways round, did the same as before, and both modems got their own settings back. The status was read 1.3 to 1.5 times a second, not 6 to 7. The PTC-IIe's own is 0, so it now gets `#STATUS 2` and `#STATUS 0`, and five scenarios in `ptc2-baseline-swapped` were recorded again for that: `connect`, `connect-cancel`, `program-exit`, `exit-linked-iss` and `exit-linked-irs`.

**Not done yet:** the list by hand in part 4, the scenarios with `-WithReports`, Cancel by hand, a PK-232 with the PTC-II, and a PTC-IIe that another program left in Packet.

## Results: PK-232 with PK-232, 2026-12-28

7.0a on COM12 and 7.2 on COM13, over the cable, no radio. Each ran as station A once.

| Part | Result |
|---|---|
| 1. Each modem by itself | All passed on both. An empty `MYPTCALL` is empty again afterwards |
| The callsign | `N0AAA/ZL` and `ZL/N0BBB` call each other and answer. `N0AAA/N0AAA` is trimmed with a message, 10 characters are refused before anything is sent, and `MYCALL` is never touched. The TNC itself takes 8 characters and refuses 9 (status 04) |
| 2. The 44 scenarios against the recordings | All passed, both ways round. `text-long` needed its second try once, see below |
| 4. On-air reports, 12 scenarios | All passed, both ways round. 162 reports, none against the format |
| **TNC → Disconnect** while calling, and during FEC | The first commands are `TC` and `RC`, and `OP` says standby before anything else is sent |
| About 1,500 characters in one FEC send | All 26 lines arrived whole, in 5 and a half minutes |

**Found: text for one station went to the next.** When a link breaks, the TNC keeps what it hasn't sent, and says `Transmit data remaining`. It then sent that to the next station it was linked with, and also in the next FEC. Both TNCs do it. Since the same night the driver sends `TC` after each link in which it gave the TNC text, and before the next call, FEC send or text (PK-232 and PK-900). With that, `leftover-text` and `leftover-text-fec` pass both ways round. Whether an SCS modem keeps text too isn't known: run both on the PTC-II and the PTC-IIe.

**The recordings were made again** that night, after the fix. Apart from setting up, the only difference from those of 2026-12-22 is the `TC` after a link, once for each station that had sent something.

**One link in about ten times out in the middle of a long text.** In 10 links with 722 characters each, one was lost, and one more in the 44 scenarios. The recordings show 200 baud failing again and again, then one TNC at 100 and the other at 200 baud until the timeout. The program does nothing in that time but listen. So the cause is in the TNCs or in the audio levels over the cable. What sets it off isn't known.

## Not covered

- The real server, until PtR-Launcher takes the reports.
- The status check every 15 seconds in the PK-232 and PK-900 drivers, which is newer than these tests. To try it: switch a connected TNC off while it listens. Within half a minute the program should say that the connection was lost. The longer scenarios should pass as before.
- Pactor-III, and every modem but these four.
- A radio. All of this is over a cable.

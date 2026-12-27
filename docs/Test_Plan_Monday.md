# Test plan for Monday, 2026-12-28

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

## Not covered

- The real server, until PtR-Launcher takes the reports.
- Pactor-III, and every modem but these four.
- A radio. All of this is over a cable.

# On-air reports

An option that tells a server which station is on the air, where, and what it is doing, for a live list of stations.

**Status:** built on 2026-12-26 and tested with simulated modems: every driver's tones and level, and two whole programs against a server on the same PC, as two PK-232s and as a PTC-II with a PTC-IIe. The test rig does that by itself, see On-air reports in [Test_Rig.md](Test_Rig.md). Still to do: real modems, on 2026-12-28 ([Test_Plan_Monday.md](Test_Plan_Monday.md)), and the real server, which doesn't take reports yet.

**The server side** belongs to the PtR-Launcher project. What it will receive is in [On_Air_Report_Format.md](On_Air_Report_Format.md). Nothing in that repo is changed from here.

**Done means:** with the box ticked, a station shows up with the right center frequency and activity within seconds of a change, and as `QRT` when it goes off the air. With the box unticked, PactorRATT makes no connection to the server at all.

## Decided

Answers from the owner, 2026-12-26.

1. Off by default, with a checkbox **Show me on the list of stations on the air**.
2. A report every 5 minutes, and 5 seconds after the last frequency change, so that scrolling sends one report and not many.
3. The radio is taken to be on USB. No LSB and no FSK for now.
4. The activity is worked out by the program and names the other station: `QSO with W1AW`.
5. A link starting or ending and Listen going on or off also send a report, on the same 5 seconds. A call and an FEC send don't.
6. `CQ` goes out with no delay. It stays for 5 minutes, or until a link starts or the frequency changes.
7. Going off the air sends `QRT`. How long the list keeps it is up to the server.
8. The grid square box only shows while reports are on. The form is `AA00aa`, with the case put right. 4 characters are enough, and then `mm` is added. It can't be left empty while reports are on.
9. `station` is 8 random ASCII characters, upper and lower case letters and digits, made once if there are none.
10. Each report says whether it is `simulated`, so that the server can send those of test stations to a duplicate of itself.
11. Each report names the type of modem, such as `PK-232`.
12. Each report has a `status`, which the user writes: up to 60 letters, digits and `. , ? ! ' - : / ( ) @ # + = % *`. Its box is on the main window under the frequency, and only there while reports are on. A new text is reported after the same 5 seconds, and it stays until it is changed, also after a restart.

These were proposed with the questions, and the owner had no objection:

13. Reports only go out with the modem connected, and a callsign, a grid square and a frequency set.
14. `level` is the highest the modem is set up to reach.
15. The address is `https://updates.pactorratt.com/checkin/pactorratt`, without the machine ID.
16. `source` is `ptr`.
17. PactorRATT doesn't show the list itself.

## Center frequency

Center = dial + the middle of the two tones. Each driver says what its middle is, because only it knows the modem's settings.

| Modem | Tones | Middle (Hz) |
|---|---|---|
| PK-232 | 2110/2310, fixed | 2210 |
| PK-900 | By its `MODEM` setting: 1 to 4 and 10 | 2210 |
| | 5 | 2338 |
| | 6 | 2550 |
| | 7, 9 and 11 | 1700 |
| | `MARK` and `SPACE`, when they are 200 Hz apart and not 2110/2310 | half their sum, whatever `MODEM` is |
| DXP38 | `TONES`, 2100/2300 unless the user changed them | half their sum, normally 2200 |
| SCS modems | `TONES` 0 or 3 | 1300 |
| | `TONES` 1 | 2200 |
| | `TONES` 2 | half of `MARK` + `SPACE` |
| | `TONES` 4 | 1500 |
| | `TONES` 5 | 1700 |

- With a PK-232, 14087.29 on the dial is 14089.5. With an SCS modem at `TONES` 4 it is 14088.0.
- A user on LSB with a PK-232 shows up 4.42 kHz too high. The checkbox's tip says that USB is assumed.
- A Pactor-III or Pactor-4 link always takes up 400 to 2600 Hz, whatever `TONES` is. The report still uses the tones, because that is where the station can be called.
- The tones can be changed in the settings editor while connected. That counts as a frequency change.

**Level:** the PK-232, PK-900 and DXP38 are 1. An SCS modem has what it is set to (`MYLEVEL`), but no more than 2 while `TONES` is below 3, because no link goes higher then.

## When a report goes out

| Event | Report | Activity |
|---|---|---|
| Reports turned on, or the modem connects | after 5 s | `Idle` or `Listening` |
| Frequency or tones changed | after 5 s | as it is |
| Link starts | after 5 s | `QSO with W1AW` |
| Link ends, Listen on or off | after 5 s | `Listening` or `Idle` |
| Callsign or grid square changed in settings | after 5 s | as it is |
| A new status text accepted | after 5 s | as it is |
| The modem took a CQ | at once | `CQ` |
| A call, or another FEC send | none of its own | `Calling W1AW` or `FEC`, if a report happens to fall then |
| 5 minutes since the last report | at once | as it is |
| Modem disconnected or lost | after 5 s | `QRT` |
| Program closed, or reports turned off | at once | `QRT` |

- There is one 5-second timer, and every change starts it again. A report that goes out at once stops it, because it has the newest of everything.
- After the 5 seconds, a report that would say the same as the last one isn't sent.
- When the last report said `Calling` or `FEC` and that is over, a new one goes out after 5 seconds. Otherwise the list would be wrong for up to 5 minutes.
- `QRT` has the frequency and the rest from the last report. Without a report before it, there is no `QRT`.
- Connecting again within the 5 seconds means no `QRT`.
- Closing the program waits up to 3 seconds for the `QRT`, while the modem is being let go. That already takes up to 6, so it adds nothing in most cases.
- A failed report makes one line in the debug log and nothing else. No window ever opens for it.

## Settings

In **Settings → Program…**, on the page **Station**:

- **Show me on the list of stations on the air.** Tip: "Every 5 minutes and after a change, sends your callsign, grid square, frequency, modem type and what you are doing, with the callsign of the station you call or are linked with, to a public list. Assumes that the radio is on USB."
- **Grid square**, grey until that is ticked (since 2026-12-31; it used to be hidden). Tip: "Such as DN22rn. With only DN22, mm is added for the middle of the square. Needed for on-air reports."
  - `dn22RN` becomes `DN22rn`, and `dn22` becomes `DN22mm`.
  - The first two letters go from A to R, and the last two from a to x. Anything else, and an empty box, keeps the window open and says why.
  - Unticking reports keeps what was in it, and then it isn't checked.
- The window can't be saved without a usable Pactor Callsign, whether the box is ticked or not (since 2026-12-30). Reports have it without `/P` and the like.

On the main window, under the frequency and only while reports are on: **On-air status**.

- Enter accepts the text, and so does a click on something else in that window. Esc puts the old one back. While it isn't accepted, **Press Enter** shows beside it.
- A window that opens in the middle of typing accepts nothing, so half a text never goes out.
- What isn't allowed can't be typed, and is left out of pasted text. It stops at 60 characters.
- It may be empty. A `QRT` still has it.

New in `settings.json`, all `SILENT` because none of it reaches the modem or the radio:

| Key | Standard |
|---|---|
| `onAirReports` | `false` |
| `gridSquare` | `""`. If reports are on and it is empty or wrong, as after an edit by hand, nothing is sent and the debug log says why |
| `onAirStatus` | `""`. After an edit by hand, what isn't allowed is left out when it is sent |
| `stationId` | `""`, filled the first time reports are on, and saved at once |

A copied PactorRATT folder has the same `stationId`. Emptying it in the file makes a new one.

## Code

| Where | What |
|---|---|
| `onair/OnAirReport` (new) | The report and its JSON. Works out the center from the dial and the tones |
| `onair/OnAirReporter` (new) | The timers, what was sent last, and the rules above. The clock and the sending are passed in, so tests need neither time nor a network |
| `modem/OnAirSignal` (new) | The answer of `onAir()` below |
| `onair/ReportSender` (new) | The POST with Java's own `HttpClient`, on a thread of its own. 5 s to connect, 10 s in all. Made only when the first report goes out |
| `onair/StatusText` (new) | Which characters the status may have |
| `ui/OnAirStatusRow` (new) | Its box on the main window |
| `onair/ReportServer` (new) | The address, and whether reports are `simulated`. Set at the start: the public server and `false` for the program, `true` for every test station |
| `radio/GridSquare` (new) | Checks and tidies the locator |
| `modem/ModemDriver` | One new method, `onAir()`: the middle of the tones and the highest level. It has no standard answer, so every driver has to give its own. It never blocks |
| Each of the 10 drivers | Its own answer. Nothing is shared between them, as for everything else in the drivers |
| `app/AppController` | Tells the reporter about each event in the table |
| `config/AppConfig`, `config/KnownSettings`, `ui/SettingsDialog` | The three settings |

The bundled Java has `java.net.http`, so no library is added and the launcher's runtime stays as it is.

## Tests

- **Reporter:** scrolling sends one report; a CQ goes at once and takes a waiting frequency change along; `CQ` ends after 5 minutes, at a link and at a new frequency; a link and its end; no report without a callsign, a grid square, a frequency or a modem; the same report isn't sent twice; each way to `QRT`; nothing at all while it is off.
- **Report:** the exact JSON in the format's example, `14089.5` and not `14089.500`, and always a dot, also on a German Windows.
- **Tones and level:** every row of the table above, for each driver by itself.
- **Grid square:** the examples above, letters out of range, and empty, which is refused with reports on and let through with them off.
- **Station ID:** 8 characters of the right kind, made once, kept as it is with its case, and made again when emptied.
- **Sender:** against a server on this PC: any 2xx, 404, 500, no answer, and a server that never replies while the program closes.
- **By hand:** a PK-232 and a PTC-II on the bench against a local server. The real address answers 404 until the PtR-Launcher side is done, which only makes a line in the debug log.

The PK-900, the DXP38 and the SCS modems other than the PTC-II and PTC-IIe can only be tested against the simulators.

## Also to do

- The operator manual: the option, what is made public, and the USB assumption. Its text that no offset is added for the tones stays true for the number on screen.
- `docs/Modem_Driver_API.md` and `docs/Testing_A_New_Modem.md`: the new method.
- The version stays as it is until the owner raises it.

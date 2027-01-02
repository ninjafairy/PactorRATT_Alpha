# Two-station test rig

Runs two copies of PactorRATT, one per PK-232, and works them by script: it presses the real buttons, records every byte to and from each TNC, and checks what each window shows. It was made to prove that moving the PK-232 code into a driver changes nothing. It works with the PTC-II too.

The rig is test code in `src/test/java/com/pactorratt/alpha/testrig`. It is never in a normal jar, and `buildAndPackage.ps1` stops if it ever finds it there.

## All open tests on real modems

`liveTests.ps1` runs them one setup at a time, repeats what failed once, and gives the PTCs the delays that a cable needs and their own back. What each part is for is in [Live_Test_Plan.md](Live_Test_Plan.md).

```powershell
.\liveTests.ps1 -Setup pk232 -Port1 COM12 -Port2 COM13 -NoRadio
```

The setups are `pk232`, `ptc` and `mixed`. `-Sim` tries the script itself, with simulated modems.

## Before you connect anything

- Join the two TNCs with an audio cable: each one's transmit audio to the other's receive audio, plus ground. The pins are in the PK-232 manual.
- **No radio connected to either TNC.** The script transmits without asking.
- Check by hand first that the two can link over the cable. Nothing below works until they do.
- Connecting runs the normal setup, so both TNCs get PactorRATT's settings.

## Running it

See what it can do, or try it with simulated TNCs and no hardware:

```powershell
.\testStations.ps1 -List
```

```powershell
.\testStations.ps1 -Sim
```

First try with real TNCs. Put in your own ports. `-Cable` is your word that no radio is connected:

```powershell
.\testStations.ps1 -Port1 COM5 -Port2 COM6 -Cable -Only connect,call-answered
```

Record the baseline. It is saved only if every scenario passes:

```powershell
.\testStations.ps1 -Port1 COM5 -Port2 COM6 -Cable -SaveBaseline src\test\resources\pk232-baseline
```

Check a later version against it:

```powershell
.\testStations.ps1 -Port1 COM5 -Port2 COM6 -Cable -Compare src\test\resources\pk232-baseline
```

There are two baselines, so each TNC had a turn as station A, which does most of the work. The program sent both firmware versions exactly the same commands, so either baseline works for comparing, whichever way round the ports are. The second one is there for its replies.

| Folder in `src\test\resources` | Station A (`-Port1`) | Station B (`-Port2`) |
|---|---|---|
| `pk232-baseline` | v7.0a | v7.2 |
| `pk232-baseline-swapped` | v7.2 | v7.0a |

Without the TNCs at hand, compare a simulated run with the same real baseline. That catches a changed command, but not a TNC that reacts differently to it. The seven scenarios that connect or disconnect were recorded again on 2027-01-01, because the callsigns stay in the TNC now and `Mf` isn't sent any more:

```powershell
.\testStations.ps1 -Sim -Compare src\test\resources\pk232-baseline
```

Leave both sets of windows alone while it runs. They open, close and take the focus.

**The TNCs' own callsigns.** A PK-232 and a PK-900 keep the callsigns that PactorRATT sets, so during a run they have N0AAA and N0BBB. At the end the rig gives each real one its own back, and says so. If a run is cut off before that, connect the TNC once in PactorRATT, which sets yours.

Other options: `-Only a,b` runs some scenarios, `-Baud` sets the port speed (9600), `-Call1` and `-Call2` set the callsigns (N0AAA and N0BBB), `-NoBuild` reuses the last test jar, `-SimNewFirmware` simulates firmware that returns to Listen after FEC, and `-SimPatched` firmware without the PD bug.

## PTC-II

`-Modem ptc2` runs the scenarios with PTC-IIs, and `-Modem ptc2e` with PTC-IIes. `-Modem2` sets another modem for station B. Those that are about something only a PK-232 has are left out, which leaves 35.

| Folder in `src\test\resources` | Station A (`-Port1`) | Station B (`-Port2`) |
|---|---|---|
| `ptc2-baseline` | PTC-II, 4.1r | PTC-IIe, 4.1r |
| `ptc2-baseline-swapped` | PTC-IIe, 4.1r | PTC-II, 4.1r |

What is sent at connect and disconnect depends on the modem's own settings, because only what isn't right already is changed. So compare each modem with its own baseline. Before recording: both modems need `TXDELAY` and `CSDELAY` near the factory values (4 and 5), or a normal call can't work.

**Recordings hold the modem's own callsign and connect text.** Take them out before they go into the project.

```powershell
.\testStations.ps1 -Sim -Modem ptc2 -Modem2 ptc2e -Compare src\test\resources\ptc2-baseline
```

With simulated PTCs, 30 of the 35 match. `connect`, `connect-cancel`, `program-exit`, `exit-linked-iss` and `exit-linked-irs` also show `TONES`, because the recorded PTC-II already had `TONES` 4, and the simulated one has 2. Any other difference is a real one.

**Recorded on 2026-12-30.** The PTC-IIe had its factory settings then, except `CHOBELL` 0. The recordings from 2026-12-23 no longer fitted: Listen is now switched off at the prompt, before the settings are read, and not in Hostmode. Another `STATUS`, `CMSG` or `REMOTE` of the modem's own shows as a difference in the five scenarios that connect or disconnect (`connect`, `connect-cancel`, `program-exit`, `exit-linked-iss`, `exit-linked-irs`), and is no fault.

```powershell
.\testStations.ps1 -Sim -Modem ptc2 -Modem2 pk232 -Only call-answered,text-both-ways
```

**A PK-232 or PK-900 with an SCS modem:** the SCS one gets `TONES` 1 in its init file. With `TONES` 4, which the driver sets otherwise, it is 710 Hz lower, and over a cable there is no dial to make up for that.

**How loud an SCS modem sends:** as loud as it does by itself. The environment variable `PTC_LEVEL` sets another level for the run, in mV peak to peak, such as `$env:PTC_LEVEL = 30`. The modem gets its own back at disconnect.

## The modems nobody has tried yet

`-Modem` takes the ID of any modem in the list: `pk900`, `ptc2ex`, `ptc2pro`, `ptc2usb`, `ptc3usb`, `dragon` or `dxp38`. There are no recordings of real ones, so there is nothing to compare with. A run shows that the driver, the windows and the other station fit together, and only that. What the simulated modem does is what the manual says, or a guess.

```powershell
.\testStations.ps1 -Sim -Modem dxp38 -Modem2 pk232
```

A volunteer's log is what counts ([`Testing_A_New_Modem.md`](Testing_A_New_Modem.md)). Make one readable with:

```powershell
python src\test\tools\read_modem_log.py log-20261223-201500.txt
```

`--settings` lists the modem's own settings from it, and `--from` and `--to` pick a time. It also reads this rig's captures.

## On-air reports

The `on-air-…` scenarios switch both stations' reports on and send them to a server inside the rig, on this PC. It checks every report against [On_Air_Report_Format.md](On_Air_Report_Format.md), and the scenarios check what each says and when it comes. They only run when they are named. A `*` stands for all that start like that:

```powershell
.\testStations.ps1 -Sim -Only on-air*
```

Two more take over 5 minutes each, because that is what they are about:

```powershell
.\testStations.ps1 -Sim -NoBuild -Only five-minutes*
```

`on-air-tones` is only for the SCS modems, so add `-Modem ptc2 -Modem2 ptc2e`. With real modems, use the ports and `-Cable` as usual.

- `on-air-reports.txt` in the run's folder has every report, with the time.
- `-WithReports` switches reports on for any other scenarios, to see that the modems still get the same commands.
- `-Reports <address>` also passes each good report on to another server, and `on-air-reports.txt` shows what that answered. **Only use the address of a server that keeps simulated reports apart.** Others would put N0AAA on the public list.
- A test station's reports always say `"simulated": true`, also with real modems. The rig's server passes on nothing without it.

## Settings that wait for a try

The `try-…` scenarios set one thing that PactorRATT has always set itself, or kept locked, and see what happens. They only run when they are named, have no recordings, and print what both stations show. For these, the stations have the untried settings open, which no build for users has. What to look at is in [Settings_Locks_Plan.md](Settings_Locks_Plan.md#what-has-to-be-tried).

```powershell
.\testStations.ps1 -Sim -Modem ptc2 -Modem2 ptc2e -Only try-*
```

Each checks at the end that the modem has its own settings again. The simulated modems answer from the manual, so only a run with real ones counts.

## One real PTC-II or PTC-IIe

One real PTC-II or PTC-IIe can be tried by itself, with no cable. FEC and calls transmit, so they are only tried with `-NoRadio`, which is your word that no radio is connected. Without it, only connecting and settings are tried: some crashes, connects that are cut off halfway, a locked modem, two settings typed in Hostmode, and a restored backup. Afterwards the modem has all its own settings again.

With `-NoRadio` it also calls nobody with `MAXERR` 255 as the modem's own, which has to end by itself. That alone takes about 6 minutes.

```powershell
.\testStations.ps1 -CheckPtc2 COM13 -Modem ptc2e -NoRadio
```

## The settings of one real PK-232 or PK-900

By itself, with no cable, and nothing is transmitted. Every setting that a user can change gets two other values and its own back. Then come a crash, two connects that are cut off halfway, commands typed by hand, and a restored backup. After each part, all settings are read and compared with those at the start. Only the two callsigns have to be the ones that were set, `N0AAA-7` and `N0AAA/P`, because they stay in the TNC. It gets its own back at the very end, also after a failure.

```powershell
.\testStations.ps1 -CheckPk232 COM13
```

For a PK-900, add `-Modem pk900`. To try it without a modem, use `SIM1` as the port. The plan for the first run is in [Test_Plan_PK232_Settings.md](Test_Plan_PK232_Settings.md).

## What you get

Each run has its own folder in `target\teststation`:

- `report.txt`: pass or fail for each scenario, and why.
- `captures\<scenario>-A.txt` and `-B.txt`: each station's bytes in both directions, what the script did, and what the windows showed, with times. Both use this PC's clock.
- `A` and `B`: the two station folders, with their settings and debug logs.

Print a capture as readable steps:

```powershell
.\testStations.ps1 -Show target\teststation\<run>\captures\seize-B.txt
```

## How runs are compared

Two correct runs never match byte for byte, so the comparison uses the commands and text each action sent, in order. Three things are left out: polls (`OP`, and a PTC-II's `G`), which depend on timing; repeated `TC`, `RC` rounds in one abort; and the random text of the PD bug check. Callsigns don't have to match.

**Recordings from before 2026-12-24.** The program then sent a PK-232 the same fixed list at each connect. Now it reads the settings first and changes only what it has to, which depends on the TNC. So when a PK-232's recording is that old, the setup and what puts the settings back are left out of the comparison. Everything after the setup still has to match.

The button presses are part of the script, so they are compared too. **A renamed button** goes into `CaptureScript.RENAMED` with its old name. The recordings are read with the names of today, so they stay good. That was done for the new names of 2026-12-31. When a button does something else on purpose, record the scenario again, in both baselines: `-Only <scenario> -SaveBaseline <folder>`.

## In the unit tests

`BaselineTest` uses the recordings in every build, with no hardware. It replays the connect sequence and checks that the TNC ends up with the same settings as then, and it checks that every frame the two TNCs sent is understood. As each flow moves into the driver, its recording gets replayed the same way.

## Measuring instead of comparing

`-Only fec-repeat` sends 60 short FEC messages from each end (about 13 minutes) and lists the ones that arrived damaged. It was written for the fault in "Text right after `PD` can lose characters" in [`BugsQuirks.md`](BugsQuirks.md). It isn't part of a normal run and has no baseline. The simulated TNC has the fault too, and always loses what comes too early: characters of the text, or a whole command.

## A random mix

`-Only wander` does what the others do one at a time and in a fixed order, in a random mix for as long as you want: calls either way, text from both ends, every kind of changeover (also one at one end and **Seize link** at the other, at the same moment), FEC, cancelled calls, a modem disconnected and connected again, and all ways to end a link. After each move both stations have to agree on who sends. Each line of text has to arrive whole, once and in order, unless something was done that may lose it, and nothing from an earlier link may turn up. A round that fails is reported with all its moves, both stations are started again, and the rest goes on. The seed it prints makes the same mix again:

```powershell
.\testStations.ps1 -Cable -Port1 COM12 -Port2 COM13 -Modem ptc2 -Modem2 ptc2e -Only wander -Minutes 60 -Seed 7
```

`-Only clash` hands the link over at one station and presses **Seize link** at the other, from the same moment to 3 seconds apart, with and without text, for 10 minutes or as long as `-Minutes` says. Then it hands the link over once more, and it has to stay there. See [When both stations change over at once](PTC-II_Plan.md#when-both-stations-change-over-at-once).

## Known firmware and the PD bug check

Each station starts with a `pk232-pd-check.txt` that says every PK-232 has the PD bug, so connecting is the same in every scenario and FEC has its three choices. `connect-first-time` deletes that file to try the check itself.

These were made for the night of 2026-12-28. They aren't part of a normal run either, and have no baselines. Any modem can do them:

| `-Only` | What it does |
|---|---|
| `text-repeat` | Sends the long text in 10 links, one after the other, and counts the ones that timed out or arrived damaged |
| `leftover-text`, `leftover-text-fec` | B aborts while A still has much to send. The next link, or the next FEC, must not get the rest |
| `disconnect-calling`, `disconnect-fec` | **Modem → Disconnect** while A calls or sends FEC, and prints what was sent, so that you can see that it stopped first |
| `fec-long` | About 1,500 characters in one FEC send. With **Normal** that takes some minutes |

`-Only fec-custom` needs a TNC without the bug as station A. It isn't part of a normal run and has no baseline. Simulated:

```powershell
.\testStations.ps1 -SimPatched -Only connect-first-time,fec-custom
```

## Limits

- Results are in `target\teststation`, so `mvn clean` deletes them. Copy a run you want to keep. The baselines are in `src\test\resources` and are safe.
- **The simulated TNCs prove nothing about real ones.** They follow the reply formats in our docs, but the link is made up. They are for checking the rig and catching mistakes early. The runner won't save a baseline from them.
- Unplugging the USB cable during a link has to be tried by hand.
- Each station folder is marked with `cable-test-station.txt`. The test jar won't start anywhere else.
- No contact is ever sent to a logging program. The stations' settings have logging off.

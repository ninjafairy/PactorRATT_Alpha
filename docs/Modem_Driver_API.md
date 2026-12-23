# Modem driver API

PactorRATT talks to a modem only through a driver. The program asks for what it wants by name, and the driver does it its own way. The PK-232 is the first driver.

**Scope:** Pactor modems, over any connection (COM port, USB, network). One modem is connected at a time. Modems that don't speak Pactor, such as VARA and ARDOP, are out of scope. There is no plugin loader: every driver is built into the one jar.

## The rule

Everything that is true of only one modem lives in that modem's driver package:

- its commands, reply formats, control bytes, status codes and timing
- the **order of steps** it needs, such as seizing the link before a disconnect
- how it prints things in received text, such as the PK-232's `>CALL <C>` connect frames
- its own settings, tool windows, pictures, tips and messages

The program never asks which modem is selected. If a new modem needs a change anywhere outside its package, the API is wrong and gets fixed there.

`ModemBoundaryTest` enforces this on every build. It counts lines outside the drivers that name a driver's classes, contain its commands, or use its words. `src/test/resources/modem-boundary-allowed.txt` lists what is left from before there were drivers. Those numbers can only go down.

A word list can't catch everything, so there is a second guard: `FakeModemDriver`, an invented modem that is nothing like a PK-232. Tests run the real controller with it.

## Adding a modem

1. Put its protocol manual in the repo. Don't guess at a protocol.
2. Write a `ModemDriver` in a new package, `com.pactorratt.alpha.modem.<name>`, with everything it needs.
3. Add one line to `ModemDrivers`: its ID, its name, and how to make its driver. The ID goes into users' settings files, so never change it.
4. Add its commands and words to `ModemBoundaryTest`.

## What is there now

The API grows as code moves, so it never has an action that no driver performs yet.

| Type | What it is |
|---|---|
| `ModemDriver` | One connection to one modem: `notReady`, `open`, `linkState`, `isOpen`, `close` |
| `ModemListener` | What a connected modem reports: text, a connect frame heard, link up, link down, call failed, state changed, connection lost |
| `LinkState` | Mode, ISS or IRS, activity and speed. Any part is null when it isn't known, or when an event has no news of it |
| `OpenResult` | Connected (model, callsign read back), refused, failed or cancelled |
| `ModemPrompts` | How a driver talks to the user while connecting. `ModemPromptDialogs` shows them |
| `DriverContext` | What a driver is given: debug log, config folder, COM ports, who hears the raw bytes, and a way to add a note to the Debug Monitor |
| `ModemDrivers` | The list of modems |

**Opening.** The driver reaches the modem, checks it, then sets it up. A question to the user comes between the check and the setup, so "no" leaves the modem as it was. After a failed open the connection may stay up, so a monitor window can still show its traffic.

**Closing.** `close(programExit)` says whether the program is ending, because the PK-232 turns UBIT 10 off only then.

**The `modem` setting.** Missing means `pk232`, since every older file is from a PK-232. A name this version doesn't know is asked about at startup, before anything connects: a guess would send one modem's commands to another. The PK-232 keeps its settings where they always were, so an older version still finds the right port.

**Events.** The program doesn't decode anything or poll for anything. The driver tells it what happened, whether the modem said so or had to be asked. In the PK-232 driver that is `Pk232Link`. It polls `OP` after each UBIT 10 push, and once a Pactor cycle while this end is IRS and idle, because the TNC doesn't announce a changeover then.

**Connect frames** (`>CALL <C>`) come as their own event, not as text, so the program never has to know what one looks like. The TNC sends each in one piece: all 26 on record did. Other monitor text is split anywhere.

**Borrowed for now.** `AppController` still sends most PK-232 commands itself, on the session inside the driver. `Pk232ModemDriver.session()` exists only for that and goes away with the last flow.

## Threading

- Calls block. Never make them on the event thread, except `isOpen`.
- Interrupting the thread cancels an open.
- One action at a time. The driver's own polls may run between the steps of one, and abort goes ahead of actions that are waiting.
- A send returns when the modem has accepted the text, not when it is on the air.
- Events arrive one at a time, in order, on a driver thread. The program moves them to the event thread.
- After `close`, no more events come.

## What comes next

| Step | What moves into the driver | State |
|---|---|---|
| 0 | Test rig and recorded baseline ([Test_Rig.md](Test_Rig.md)) | Done |
| 1 | Connect, check, setup, close, the `modem` setting | Built, and matches the baseline on two real TNCs |
| 2 | Decoding what the modem sends, polling, link state, connect frames | Built, and matches the baseline on two real TNCs |
| 3 | The actions below, one at a time | |
| 4 | Tool windows, settings, macros, `[INIT]`, tips and wording | |
| 5 | `hostmode` itself, leaving the allowed list empty | |
| 6 | A second modem, once its model is chosen and its manual is in the repo | |

Actions still to come: Listen, call, cancel, send text, send then disconnect, send then change over, disconnect now, change over now, seize, FEC, abort, mailbox, and XMIT Inhibit. Listen, FEC and its speeds, long path, seize, mailbox and XMIT Inhibit are optional. The program hides what a modem doesn't have.

Changes in behavior that come with later steps:

1. A new link shows its role as "checking" until the modem answers, not as IRS.
2. Exiting while IRS sends `AG` then `TC`, the same as Emergency Disconnect. Today it is the other way round.
3. Control characters pasted into text are removed, so a pasted CTRL-D can't disconnect.
4. COM port and PK-232 settings move into one **Settings → Modem…** window.

Already changed:

- Step 1: the firmware window that **Display Startup** shows counts down on its OK button, like the in-testing notice already did.
- Step 2: if the TNC's own disconnect message is missed, the link also ends on screen when the TNC is back in Listen. Before, it ended only when the TNC was in standby, and otherwise stayed "linked".
- Step 2: the message when Listen can't be turned on says "Current mode" instead of "Current OPMODE".

## PK-232 control map

What the program sends today, taken from the recordings in `src/test/resources/pk232-baseline`. `OP` polls are left out.

| Action | Sent |
|---|---|
| Connect | Autobaud `*`, Host Mode entry if needed, `AE6` and four `MM`, then `HPN` `EAN` `PBY` `PH0` `WON` `ML` `Mf` `AA` `Pt` `UB10 ON`, `XOY` if XMIT enable on launch is set, the `[INIT]` lines, then `ML` and `XO` to read back |
| Disconnect from the TNC menu | `HON` |
| Program exit | `UB10 N`, `HON` |
| Listen on / off | `PN` / `Pt` |
| Call | `PG` + callsign, with `!` in front for long path |
| Cancel a call | `TC`, `RC`, then `PN` if Listen is on |
| Send text | Channel 0 data, CR line ends, 330 characters a block |
| CHO after traffic | Compose text if any, then `$1A` in a block of its own |
| Dump traffic & CHO NOW! | `TC`, `$1A` |
| Canned CHO | Canned text + `$1A` in one block |
| Disc. when finished | Compose text if any, then waiting App TX text + `$04` in one block |
| Disconnect now | `TC`, `$04` |
| Canned text disc. | Canned text + `$04` in one block |
| Emergency Disconnect | `AG` if IRS, `TC`, `$04` |
| Close the window, Disconnect | `AG` if IRS, `TC`, `de CALL SK` + `$04` in one block |
| Exit during a link, Disconnect | `TC`, `AG` if IRS, `$04` |
| Seize | `AG` |
| Abort | `TC`, `RC`, up to 10 rounds until `OP` shows the link or FEC is down |
| FEC and CQ | `PD`, `PD1,1` (Fast) or `PD2,2` (200 baud), then text + `$04` in one block |
| After a link or FEC, Listen on | `PN` if the TNC is in standby. A station that was called while listening goes back by itself |
| XMIT Inhibit on / off | `XON` / `XOY` |
| Mailbox check / turn off | `TL` when an ARQ window opens / `TLN` |

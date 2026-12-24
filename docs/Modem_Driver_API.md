# Modem driver API

PactorRATT talks to a modem only through a driver. The program asks for what it wants by name, and the driver does it its own way. There are nine. Three are proven on real modems: the AEA PK-232, the SCS PTC-II and the SCS PTC-IIe. Six are written from the manuals and wait for someone who has the modem: the SCS PTC-IIex, PTC-IIpro, PTC-IIusb, PTC-IIIusb and P4dragon, and the HAL DXP38. Each of those has a document in [`Drivers`](Drivers), with what is uncertain about it.

**Scope:** Pactor modems, over any connection (COM port, USB, network). One modem is connected at a time. Modems that don't speak Pactor, such as VARA and ARDOP, are out of scope. There is no plugin loader: every driver is built into the one jar.

## The rule

Everything that is true of only one modem lives in that modem's driver package:

- its commands, reply formats, control bytes, status codes and timing
- the **order of steps** it needs, such as seizing the link before a disconnect
- how it prints things in received text, such as the PK-232's `>CALL <C>` connect frames
- its own settings, tool windows, pictures, tips and messages

The program never asks which modem is selected. If a new modem needs a change anywhere outside its package, the API is wrong and gets fixed there.

`ModemBoundaryTest` enforces this on every build. It fails on any line outside a driver that names a driver's classes, contains its commands, or uses its words, comments included. There are no exceptions.

A word list can't catch everything, so there is a second guard: `FakeModem`, an invented modem that is nothing like a PK-232. Tests run the real controller and windows with it. One version can do most things. The other can only call and answer, so everything else must be hidden.

## Adding a modem

1. Put its protocol manual in the repo. Don't guess at a protocol.
2. In a new package, `com.pactorratt.alpha.modem.<name>`, write a `ModemType` that describes it and a `ModemDriver` that runs one connection, with everything they need. `Pk232Modem` is the example.
3. Add the type to `ModemDrivers.builtIn`. Its ID goes into users' settings files, so never change it.
4. In `ModemBoundaryTest`, add its commands and words to the patterns.
5. Nobody has it at hand? Then `tested` returns false, and `docs/Drivers/<modem>.md` lists every assumption, what happens if it is wrong, and what the log would show. [`Testing_A_New_Modem.md`](Testing_A_New_Modem.md) is for the volunteers. When their logs prove it, return true.

**An SCS modem** starts as a full copy of another's package, and shares nothing with it. So when a bug turns up in one, look for it in all of them.

## What is there now

The API grows as code moves, so it never has an action that no driver performs yet.

| Type | What it is |
|---|---|
| `ModemType` | One kind of modem: what the program must know without a connection. Its ID, name, options, features, what is sure about FEC, tools, wording, and how to make a driver |
| `ModemDriver` | One connection to one modem, and everything it can be asked to do |
| `ModemListener` | What a connected modem reports: text, a connect frame heard, link up, link down, call failed, FEC ended, FEC choices changed, state changed, connection lost |
| `LinkState` | Mode, ISS or IRS, activity and speed. Any part is null when it isn't known, or when an event has no news of it |
| `OpenResult` | Connected (model, callsign read back), refused, failed or cancelled |
| `Feature` | What only some modems can do |
| `Fec`, `FecMode`, `FecAbility` | One way to send FEC (Pactor level, speed, cycle, repeats), one with a name of its own, and all that a modem can do |
| `ModemOption`, `OptionValues` | Something the user can set for one modem, and the values. `ComPortOptions` has the usual ones for a modem on a COM port |
| `ModemAction`, `StartupWarning` | What a driver can explain in a button's tip, and its part of the warning at every start |
| `ModemTool`, `ToolHost` | An entry in Dev Tools that belongs to the modem, and what it gets from the program |
| `TrafficReader`, `CommandBox` | How the Debug Monitor splits this modem's traffic into messages, and what to fill in to send a command |
| `ModemPrompts` | How a driver talks to the user while connecting. `ModemPromptDialogs` shows them |
| `DriverContext` | What a driver is given: debug log, config folder, COM ports, who hears the raw bytes, and a way to add a note to the Debug Monitor |
| `ModemDrivers` | The list of modem types |

**Opening.** The driver reaches the modem, checks it, then sets it up. A question to the user comes between the check and the setup, so "no" leaves the modem as it was. After a failed open the connection may stay up, so a monitor window can still show its traffic.

**Closing.** `close(programExit)` says whether the program is ending, because the PK-232 turns UBIT 10 off only then.

**The `modem` setting.** Missing means `pk232`, since every older file is from a PK-232. A name this version doesn't know is asked about at startup, before anything connects: a guess would send one modem's commands to another. The PK-232 keeps its settings where they always were, so an older version still finds the right port.

**Options.** Each modem lists its own, and **Settings → Modem…** and the startup prompt are built from that list. A modem without a COM port simply has no COM port field. Every modem but the PK-232 saves its options in an object with its ID as the name, so no older version ever opens another modem's port. Only the selected modem's options are asked for when they are missing.

| Marked | Means |
|---|---|
| `askedWhenMissing` | A wrong value could change what goes on the air, so the user is asked at startup when it is missing or unreadable |
| `ofConnection` | How the modem is reached. Changing it disconnects. The rest take effect at the next connect |

`ModemOption.leftToModem` is for a number that the modem keeps itself until the user sets one, such as the PTC-II's audio levels. The settings window shows what the modem has (`ModemType.modemsOwn`), and that isn't saved as the user's choice.

**The modem's own settings.** A modem that has `ModemType.parameters` gets a settings editor: `ModemParameter` is one setting, with the manual's text and what it may be, `ModemParameters` keeps what the user wants instead of the modem's own, and `ModemDriver.setParameter` changes one on a connected modem. `ModemType.visitSettings` goes to the modem without connecting, to restore a `SettingsBackup`.

**Features.** The program hides what belongs to a feature the modem doesn't have, and never uses its actions: Listen, long path, Seize, the Connect list, XMIT Inhibit, the mailbox warning. A modem that can't send FEC has no FEC buttons, and one with a single way has no choice to show. FEC/Monitor goes only when there is neither Listen nor FEC.

**FEC.** `ModemType.fec` says what is sure before connecting, and `ModemDriver.fec` what the connected modem can do, which may be more: a PK-232 without the PD bug, or a license. A driver lists named ways, and every custom way it can do. The program builds the FEC window, the **Custom FEC** popup and the CQ editor from that list, so the popup never offers what doesn't go together. It keeps the user's choices for each modem (`FecSettings`), and sends the standard way when the modem can't do what was chosen.

**A feature that turns out to be missing.** `ModemType.features` says what this kind of modem can do as far as anyone knows. If a connected one can't do something after all, such as a DXP38 whose firmware has no Listen any more, `ModemDriver.missing` says so and the program hides it.

**A modem nobody has tried yet.** `ModemType.tested` is false until someone has used the driver with a real one. Until then the program lists it as "(untested)", asks once in a run before it connects, and writes a `ModemLog` of each connection to `config/modems/<ModemType.folder>/log-<date>-<time>.txt`, for a volunteer to send back: every byte both ways, everything the program asked the driver with its result, everything the driver reported, and each line of the debug log, whether that is on or off. When connecting fails, the message names the file. The last ten are kept.

- The driver needs to do nothing for this. A `debugLog.info` where it decides something makes the log easier to follow.
- `python src/test/tools/read_modem_log.py LOG` makes such a log readable.
- What the program holds is then a wrapper around the driver, so a tool window of the driver's own must not cast `ToolHost.modem`.

**Picking another modem** works only while disconnected. Its tool windows close, the Debug Monitor switches over, and every open window shows what the new modem can do.

**Tools** are windows of the modem's own. They can be opened before connecting and stay open through a disconnect, so a failed connect can be watched. One that shows traffic keeps the port open after a failed connect, until it is closed.

**Wording.** A button's tip is the program's explanation, then the driver's detail: "Hand the link over now and drop unsent text (TC, then CTRL-Z)."

**Events.** The program doesn't decode anything or poll for anything. The driver tells it what happened, whether the modem said so or had to be asked. In the PK-232 driver that is `Pk232Link`. It polls `OP` after each UBIT 10 push, and once a Pactor cycle while this end is IRS and idle, because the TNC doesn't announce a changeover then.

**Connect frames** (`>CALL <C>`) come as their own event, not as text, so the program never has to know what one looks like. The TNC sends each in one piece: all 26 on record did. Other monitor text is split anywhere.

**Actions.** Each button asks for what the user wants, and the driver knows the steps.

| Action | What it does |
|---|---|
| `setListen` | Keeps the modem listening or not. During a call, link or FEC send the driver only takes note, and sees to it afterwards |
| `call`, `cancelCall` | Start and stop calling a station |
| `sendText` | Send committed text |
| `sendThenDisconnect`, `sendThenChangeover` | Send text, then disconnect or hand over once it has all been sent |
| `disconnectNow` | Drop unsent text and disconnect, whichever end is sending. May sign off first |
| `changeoverNow`, `seize` | Hand the link over now, or take it |
| `sendFec` | Send FEC, in one of the ways the driver lists. An event says when it is over |
| `abort` | Force a link or an FEC send down, trying for a while |
| `transmitInhibited`, `setTransmitInhibit` | Only with that feature |
| `mailboxOn`, `turnMailboxOff` | Only with that feature |
| `macroCommand` | Run a `\` macro line. A modem that takes none refuses, which stops the macro |
| `sendTyped` | Send what was typed in the Debug Monitor, connected or not |

An action returns what it did in the modem's own words. The program writes the rest: "Seize — sent AG."

**Text can't act as a command.** The PK-232 driver leaves out CTRL-B, C, D, E, F, T, X and Z, which the TNC would act on.

## Threading

- Calls block. Never make them on the event thread, except `isOpen`.
- Interrupting the thread cancels an open.
- One action at a time. The driver's own polls may run between the steps of one. An abort stops an action that is partway, and any that are waiting.
- A send returns when the modem has accepted the text, not when it is on the air.
- Events arrive one at a time, in order, on a driver thread. The program moves them to the event thread.
- After `close`, no more events come.

## What comes next

| Step | What moves into the driver | State |
|---|---|---|
| 0 | Test rig and recorded baseline ([Test_Rig.md](Test_Rig.md)) | Done |
| 1 | Connect, check, setup, close, the `modem` setting | Done |
| 2 | Decoding what the modem sends, polling, link state, connect frames | Done |
| 3 | Every action | Done |
| 4 | Tool windows, settings, macros, `[INIT]`, tips and wording | Done |
| 5 | `hostmode` itself, so the check has no exception left. Then both manuals | Done |
| 6 | A second modem, the SCS PTC-II ([PTC-II_Plan.md](PTC-II_Plan.md)). The FEC rework comes first, for both modems | Done, except for the manuals |
| 7 | The settings editor, and the SCS PTC-IIe ([PTC_Settings_Plan.md](PTC_Settings_Plan.md)) | Done, except for the manuals |
| 8 | Six more modems, written from their manuals ([Drivers](Drivers)) | Written. Waits for volunteers |

Every step matched the baseline on two real TNCs, all 43 scenarios, before the next began. So did the FEC rework after them, which added a 44th, `connect-first-time`.

What has changed for the user so far:

- Step 1: the firmware window that **Display Startup** shows counts down on its OK button, like the in-testing notice already did.
- Step 2: if the TNC's own disconnect message is missed, the link also ends on screen when the TNC is back in Listen. Before, it ended only when the TNC was in standby, and otherwise stayed "linked".
- Step 2: the message when Listen can't be turned on says "Current mode" instead of "Current OPMODE".
- Step 3: a new link shows its role as "checking" until the modem answers. It used to show IRS, right or not.
- Step 3: exiting while IRS sends `AG` then `TC`, the same as Emergency Disconnect. It used to be the other way round.
- Step 3: characters the modem would act on are left out of text, so a pasted CTRL-D can't disconnect.
- Step 3: FEC text waits until the TNC reports that it is ready, usually under a tenth of a second, and nothing else is sent meanwhile. Sent at once, it could lose its first characters ([BugsQuirks.md](BugsQuirks.md)).
- Step 3: after a call that nobody answers, the TNC goes back to Listen if Listen is on. It used to stay in standby, hearing nothing, while the screen said Listen. The same goes for an FEC window that opens again when an ARQ window is closed.
- Step 3: some notices are worded differently, such as "Seize — sent AG." for "Seize — sent."
- Step 4: **Settings → Modem…** replaces **COM Port…** and the empty **TNC…** item. Wrap, XMIT enable on launch and Display Startup are there now, not in Program and Debug settings. Saved values are kept.
- Step 4: saving there disconnects only when a connection setting changed. The COM Port window always disconnected.
- Step 4: button tips say what the button does in plain words, then the commands. The Connect list is called **Connect**, not `<C>onnect`.
- Step 4: the Debug Monitor's command box is labeled Command, and an error when sending no longer has its own warning for the wrong length.
- Step 4: the PD bug check waits until the TNC is ready before it sends its text, the same as an FEC send.

- FEC rework: the first connect to a TNC with new firmware runs the PD bug check, after a message. The result decides the FEC choices: Fast, Normal and 200 baud, or Normal and Custom.
- FEC rework: a CQ goes out the way the CQ editor says, not the way the FEC window has selected.

- The PTC-II can be picked under **Settings → Modem**. Nothing changes for a PK-232.

## PTC-II control map

What the program sends, as recorded in `src/test/resources/ptc2-baseline`. All of it goes to the Pactor channel in CRC-Hostmode. Those with `#` are commands from the modem's main menu. The polls, `G` on channel 255 and `G3` on 254 ten times a second, are left out.

| Action | Sent |
|---|---|
| Connect | At the prompt: return, `LOCK`, 63 settings read, then each line of `init.ini` that differs, such as `TXDELAY 4`, and read back, then `JHOST4`. A modem already in Hostmode gets `#DD` if it is sending, then `JHOST0`, first. In Hostmode: `%T` to check the channel, then only what isn't right already out of `I CALL` `#MYLEVEL n` `#PSKAMPL n` `#FSKAMPL n` `#BOX 0` `#REMOTE 0` `#CMSG 0` `#HCR 0` `#PDUPLEX 0` `%L 0`, then `I` to read back. A locked modem shows none of its settings, so it gets `LOCK 0` before they are read, and `LOCK 1` last of all at the disconnect |
| Disconnect from the TNC menu, program exit | `#DD` if it is sending, the modem's own values for all it changed, `JHOST0`, then those are read at the prompt, and set there if one isn't right. After a macro or Debug Monitor command that may have changed a setting, all 63 are read and compared |
| Listen on / off | `%L 1` / `%L 0`. The modem goes back to listening by itself after a link or FEC |
| Call | `C CALL`, with `!` in front for long path |
| Cancel a call, Abort | `#DD` |
| Send text | Text packets of up to 256 characters, CR line ends |
| CHO after traffic, Canned CHO | The text if any, `%Q` |
| Dump traffic & CHO NOW! | `%C`, `%Q` |
| Disc. when finished, Canned text disc. | The text if any, `D` |
| Disconnect now, Emergency Disconnect, close or exit during a link | `%I` if IRS, `%C`, the sign-off if any, `D` |
| Seize | `%I` |
| FEC and CQ | `#U *times`, `#U mode`, the text once the status shows FEC, `#D` |

## PK-232 control map

What the program sends, taken from the recordings in `src/test/resources/pk232-baseline`. `OP` polls are left out.

| Action | Sent |
|---|---|
| Connect | Autobaud `*`, Host Mode entry if needed, `AE6` and four `MM`, then `HPN` `EAN` `PBY` `PH0` `WON` `ML` `Mf` `AA` `Pt` `UB10 ON`, `XOY` if XMIT enable on launch is set, the `[INIT]` lines, then `ML` and `XO` to read back |
| Disconnect from the TNC menu | `HON` |
| Program exit | `UB10 N`, `HON` |
| Listen on / off | `PN` / `Pt` |
| Call | `PG` + callsign, with `!` in front for long path |
| Cancel a call | `TC`, `RC`, then `PN` if Listen is on |
| No answer, Listen on | `PN`, once the TNC gives up |
| Send text | Channel 0 data, CR line ends, 330 characters a block |
| CHO after traffic | Compose text if any, then `$1A` in a block of its own |
| Dump traffic & CHO NOW! | `TC`, `$1A` |
| Canned CHO | Canned text + `$1A` in one block |
| Disc. when finished | Compose text if any, then waiting App TX text + `$04` in one block |
| Disconnect now | `TC`, `$04` |
| Canned text disc. | Canned text + `$04` in one block |
| Emergency Disconnect | `AG` if IRS, `TC`, `$04` |
| Close the window, Disconnect | `AG` if IRS, `TC`, `de CALL SK` + `$04` in one block |
| Exit during a link, Disconnect | `AG` if IRS, `TC`, `$04` |
| Seize | `AG` |
| Abort | `TC`, `RC`, up to 10 rounds until `OP` shows the link or FEC is down |
| First connect to new firmware | After the setup: `XO`, `XON` if transmitting was allowed, `PD1,3`, 32 random characters + `$04`, then `XOY` once the TNC has left FEC |
| FEC and CQ | `PD`, `PD1,1` (Fast) or `PD2,2` (200 baud), then text + `$04` in one block. Without the PD bug, `PD` or any `PDn,x` |
| After a link or FEC, Listen on | `PN` if the TNC is in standby. A station that was called while listening goes back by itself |
| XMIT Inhibit on / off | `XON` / `XOY` |
| Mailbox check / turn off | `TL` when an ARQ window opens / `TLN` |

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
| `ModemType` | One kind of modem: what the program must know without a connection. Its ID, name, options, features, what it takes as callsigns, what is sure about FEC, tools, wording, its quick start guide on the web, and how to make a driver |
| `ModemDriver` | One connection to one modem, and everything it can be asked to do |
| `ModemListener` | What a connected modem reports: text, a connect frame heard, link up, link down, call failed, FEC ended, FEC choices changed, state changed, connection lost |
| `LinkState` | Mode, ISS or IRS, activity and speed. Any part is null when it isn't known, or when an event has no news of it |
| `OwnCalls` | The user's two callsigns: one for Pactor, and one for anything else |
| `OpenResult` | Connected (model, callsign read back), refused, failed or cancelled |
| `Feature` | What only some modems can do |
| `Fec`, `FecMode`, `FecAbility` | One way to send FEC (Pactor level, speed, cycle, repeats), one with a name of its own, and all that a modem can do |
| `OnAirSignal` | What a connected modem puts on the air: the middle of its tones, and the highest Pactor level it is set up to reach |
| `ModemOption`, `OptionValues` | Something the user can set for one modem, and the values. `ComPortOptions` has the usual ones for a modem on a COM port |
| `ModemAction`, `StartupWarning` | What a driver can explain in a button's tip, and its part of the warning at every start |
| `ModemTool`, `ToolHost` | An entry in Dev Tools that belongs to the modem, and what it gets from the program |
| `TrafficReader`, `CommandBox` | How the Debug Monitor splits this modem's traffic into messages, and what to fill in to send a command |
| `ModemPrompts` | How a driver talks to the user while connecting. `ModemPromptDialogs` shows them |
| `DriverContext` | What a driver is given: debug log, config folder, COM ports, who hears the raw bytes, and a way to add a note to the Debug Monitor |
| `ModemDrivers` | The list of modem types |

**Opening.** The driver reaches the modem, checks it, then sets it up. A question to the user comes between the check and the setup, so "no" leaves the modem as it was. After a failed open the connection may stay up, so a monitor window can still show its traffic.

**The user's callsigns.** `open` gets both (`OwnCalls`). Every modem has one for Pactor, and the program goes by that one everywhere else too. A modem that also has one for other modes, such as packet, says what it is for in `ModemType.callsignUse`. Without that, the user can't type it. `pactorCallsignProblem` and `callsignProblem` say in words for the user why the modem can't take one. The program asks them before it saves the settings, when another modem is picked, and before it connects. A driver checks again, and an empty callsign means that the modem keeps its own.

**Closing.** `close(programExit)` says whether the program is ending, because the PK-232 turns UBIT 10 off only then. A driver takes the modem off the air before anything else. If the modem doesn't confirm that it has stopped, the driver warns the user to look at the radio and switch the modem off, except when the program is ending.

**The `modem` setting.** Missing means `pk232`, since every older file is from a PK-232. A name this version doesn't know is asked about at startup, before anything connects: a guess would send one modem's commands to another. The PK-232 keeps its settings where they always were, so an older version still finds the right port.

**Options.** Each modem lists its own, and **Settings → Modem…** and the startup prompt are built from that list, in its order. An option says what the user sees in front of it, and with `withUnit` what is behind it. An `onOff` one is a box to tick, with what ticking it does beside it. Options that follow each other with the same words in front share them. `shownAs` has what the user sees instead of the values in the file, such as None for `NONE`.

A modem without a COM port simply has no COM port field. A port can only be picked, never typed (since 2026-12-31). The list has the ones a modem can be on, with their Windows names, and the rest after **Show all ports** (`ComPorts.canBeModem`). Every modem but the PK-232 saves its options in an object with its ID as the name, so no older version ever opens another modem's port. Only the selected modem's options are asked for when they are missing.

| Marked | Means |
|---|---|
| `askedWhenMissing` | A wrong value could change what goes on the air, so the user is asked at startup when it is missing or unreadable |
| `ofConnection` | How the modem is reached. Changing it disconnects. The rest take effect at the next connect |

`ModemOption.leftToModem` is for a number that the modem keeps itself until the user sets one, such as the PTC-II's audio levels. The settings window shows what the modem has (`ModemType.modemsOwn`), and that isn't saved as the user's choice.

**The modem's own settings.** A modem that has `ModemType.parameters` gets a settings editor: `ModemParameter` is one setting, with the manual's text and what it may be. `ModemParameters` keeps what the user wants instead of the modem's own, its `usual` is what the driver sets when the user has chosen nothing, such as `TONES` 4 on the SCS modems, and `ModemDriver.setParameter` changes one on a connected modem. `ModemType.visitSettings` goes to the modem without connecting, to restore a `SettingsBackup`. A modem that can't show its settings, such as the DXP38, says so with `ModemParameters.modemShowsThem`: the editor then has no column for what the modem has, and nothing to restore.

**Which settings a user may change.** Each `ModemParameter` has an `Access`, and unless it is free, the reason in words for the user:

- `FREE`: a preference. The driver may have a default for it (`usual`).
- `RISKY`: PactorRATT works with other values, but something unexpected can happen. The user has to unlock it first, and the reason says what can go wrong. The driver has to use what the user chose, not only set its own.
- `LOCKED`: PactorRATT breaks with another value, or it makes no difference.
- `ELSEWHERE`: it is set in another window, and the reason says which.

What was locked is only opened after a try on a real modem. Until then the SCS drivers have it in `NOT_TRIED`, and only a type made with `forATry` lets a test change it. Every setting of every modem, and why: [Settings_Locks_Plan.md](Settings_Locks_Plan.md).

**Features.** The program hides what belongs to a feature the modem doesn't have, and never uses its actions: Listen, long path, **Seize link**, the list **Being called**, XMIT Inhibit, the mailbox warning. A modem that can't send FEC has no FEC buttons, and one with a single way has no choice to show. **Monitor (FEC)** goes only when there is neither Listen nor FEC.

**FEC.** `ModemType.fec` says what is sure before connecting, and `ModemDriver.fec` what the connected modem can do, which may be more: a PK-232 without the PD bug, or a license. A driver lists named ways, and every custom way it can do. The program builds the FEC window, the **Custom FEC** popup and the CQ editor from that list, so the popup never offers what doesn't go together. It keeps the user's choices for each modem (`FecSettings`), and sends the standard way when the modem can't do what was chosen.

**On-air reports.** `ModemDriver.onAir` gives the middle of the modem's two tones in Hz and the highest Pactor level a link can reach with its settings as they are now. The program adds the tones to the dial frequency and reports that ([On_Air_Reports_Plan.md](On_Air_Reports_Plan.md) has the values for each modem). It is asked on the event thread, so a driver works it out when it connects and after each `setParameter`, and only returns it.

**A feature that turns out to be missing.** `ModemType.features` says what this kind of modem can do as far as anyone knows. If a connected one can't do something after all, such as a DXP38 whose firmware has no Listen any more, `ModemDriver.missing` says so and the program hides it.

**A modem nobody has tried yet.** `ModemType.tested` is false until someone has used the driver with a real one. Until then the program lists it as "(untested)", asks once in a run before it connects, and writes a `ModemLog` of each connection to `config/modems/<ModemType.folder>/log-<date>-<time>.txt`, for a volunteer to send back: every byte both ways, everything the program asked the driver with its result, everything the driver reported, and each line of the debug log, whether that is on or off. When connecting fails, the message names the file. The last ten are kept.

- The driver needs to do nothing for this. A `debugLog.info` where it decides something makes the log easier to follow.
- `python src/test/tools/read_modem_log.py LOG` makes such a log readable.
- What the program holds is then a wrapper around the driver. `ToolHost.modem` gives the driver itself, because a modem's own windows need more of it than `ModemDriver` has.

**Picking another modem** works only while disconnected. Its tool windows close, the Debug Monitor switches over, and every open window shows what the new modem can do.

**Tools** are windows of the modem's own. They can be opened before connecting and stay open through a disconnect, so a failed connect can be watched. One that shows traffic keeps the port open after a failed connect, until it is closed.

**Wording.** A button's tip is the program's explanation, then the driver's detail: "Hand the link over now and drop unsent text (TC, then CTRL-Z)."

**Events.** The program doesn't decode anything or poll for anything. The driver tells it what happened, whether the modem said so or had to be asked. In the PK-232 driver that is `Pk232Link`. It polls `OP` after each UBIT 10 push, and once a Pactor cycle while this end is IRS and idle, because the TNC doesn't announce a changeover then.

**The status check** (since 2026-12-29, PK-232 and PK-900). The TNC says each thing once, and one that is switched off says nothing. So every 15 seconds the driver asks with `OP`, between actions, and compares:

| The program thinks | `OP` shows | What happens |
|---|---|---|
| Calling | Not calling any more | After a second look 2 s later the call ends as if `Timeout` had come, and Listen comes back |
| Linked | No link | After a second look 2 s later the link ends |
| Listening | Standby | After a second look 2 s later `PN` |
| Nothing is going on, or still calling | A call, a link or FEC that the program knows nothing of | One warning, when five checks in a row found it. That takes a minute. A call or link that begins or ends in between starts the count again. Nothing is stopped, because it can be a link that the user wants |
| Anything | No answer, three times in about 12 s | The connection counts as lost. During a call, a link or FEC, `TC` and `RC` go out first, in case the TNC still hears |

**Why a minute:** a TNC that is called is in ARQ before it says `CONNECTED to`. On 2026-12-29 that took a second in most links over a cable, 10 in 5 of 62, and 25 in one later the same night. A link that fails for a minute ends by itself. The first version warned after two checks, and did so in two ordinary links.

The second and third try begin with a double `SOH` and `GG`, in case the TNC is stuck in the middle of a block. The Debug Monitor shows `status check` before each one. The SCS and DXP38 drivers ask their modems all the time anyway.

**Connect frames** (`>CALL <C>`) come as their own event, not as text, so the program never has to know what one looks like. The TNC sends each in one piece: all 26 on record did. Other monitor text is split anywhere.

**Actions.** Each button asks for what the user wants, and the driver knows the steps.

| Action | What it does |
|---|---|
| `setListen` | Keeps the modem listening or not. During a call, link or FEC send the driver only takes note, and sees to it afterwards |
| `call`, `cancelCall` | Start and stop calling a station. `call` throws `StillSending` when it failed and the modem may be calling all the same, so that Cancel stays |
| `sendText` | Send committed text |
| `sendThenDisconnect`, `sendThenChangeover` | Send text, then disconnect or hand over once it has all been sent |
| `disconnectNow` | Drop unsent text and disconnect, whichever end is sending. May sign off first |
| `changeoverNow`, `seize` | Hand the link over now, or take it |
| `sendFec` | Send FEC, in one of the ways the driver lists. An event says when it is over. If it fails, the driver stops the modem, or throws `StillSending` when it couldn't, so that Abort stays on |
| `abort` | Force a link or an FEC send down, trying for a while |
| `transmitInhibited`, `setTransmitInhibit` | Only with that feature |
| `mailboxOn`, `turnMailboxOff` | Only with that feature |
| `macroCommand` | Run a `\` macro line. A modem that takes none refuses, which stops the macro |
| `sendTyped` | Send what was typed in the Debug Monitor, connected or not |

An action returns what it did in the modem's own words. The program writes the rest: "Seize link — sent AG."

**Text can't act as a command.** The PK-232 driver leaves out CTRL-B, C, D, E, F, T, X and Z, which the TNC would act on.

## Threading

- Calls block. Never make them on the event thread, except `isOpen`.
- Interrupting the thread cancels an open. The driver then gives the modem its own settings back and closes the port before it throws.
- One connection at a time: the program opens the next one only when `close`, or a cancelled `open`, of the last one has returned. Closing the program waits up to 6 s for them.
- One action at a time. The driver's own polls may run between the steps of one. An abort stops an action that is partway, and any that are waiting.
- A send returns when the modem has accepted the text, not when it is on the air.
- Events arrive one at a time, in order, on a driver thread. The program moves them to the event thread.
- `close` ends a call, a link or an FEC send before it lets the modem go.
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
| 9 | The settings editor for the PK-232 and the DXP38, and the [PK-900](Drivers/PK-900.md) as its own modem ([PK232_Pactor_Settings.md](PK232_Pactor_Settings.md)) | Written, and tried on simulated modems. The PK-232 is next ([plan](Test_Plan_PK232_Settings.md)) |
| 10 | The DSP-2232 | Later |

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
- Step 9: the PK-232 gets its own settings back at disconnect. Before, it kept PactorRATT's. Connecting takes some seconds longer, because its settings are read first.
- Step 9: compression (`PTHUFF`) is on by default. Before, PactorRATT always turned it off. The TNC only uses it where it makes the text shorter.
- Step 9: the start-up warning says that settings are changed while connected and put back. It used to say that they are wiped.
- Step 9: connecting again right after a disconnect or a cancelled connect waits until the modem has its settings back. Before, the second try could find the port busy.
- Step 9: closing the Debug Monitor while connecting no longer leaves the program deaf to what the modem reports.
- Step 9: `config.ini` is replaced by `init.ini` in the modem's own folder. The old lines are taken over once.
- Step 9: who used a PK-900 as "PK-232" has to pick "PK-900" once.

Settings with a lock, 2026-12-29 ([Settings_Locks_Plan.md](Settings_Locks_Plan.md)):

- Risky settings such as `TONES` can only be changed after **Unlock risky settings**. What was chosen before stays in use.
- Every setting says why it is locked, or what can go wrong. A default no longer looks locked.
- SCS modems don't answer AMTOR calls while connected (`ARX` 0), and always give up calling in the end (`MAXERR` at most 254).
- When an SCS modem has restarted, the message says so.
- DXP38: a link in which the other station sends nothing for minutes no longer costs the connection.

After the [red team report](Red_Team_Report.md), 2026-12-25:

- A PK-232 or PK-900 is taken off the air when a call or an FEC send fails, and before it is let go. If a failed call can't be stopped, the Calling window and Cancel stay. A lost answer no longer turns Abort off during FEC.
- The SCS and DXP38 drivers do the same after a call or an FEC send that failed. The SCS ones also check that a cancelled call has stopped, and none of them lets a second **Begin ARQ** take Cancel away from a call that goes on.
- The Calling window stays until the modem has stopped calling. If it doesn't, a message says so and Cancel works again.
- An ARQ window closed with Abort stays open if the abort fails.
- Disconnecting the TNC ends the ARQ window, and asks first during a link. So does a change to the modem's connection settings.
- Exit asks during a call or an FEC send too.
- Send FEC and CQ are off during a send. FEC text goes on the transcript once the modem has taken it, and back into App TX if it doesn't.

After the review of all windows, 2026-12-31:

- One settings window with six pages. A modem's options are the first page. **Save** keeps all pages, and disconnects only when a connection setting changed.
- After the first start has asked for the callsign, the settings open at that page. **Save** then connects.
- The FEC window has no **Waiting to send** any more. **Send FEC** sends all of Compose, and nothing else starts a send but **CQ**. Text that the modem didn't take goes back into Compose.
- **Help** opens the modem's quick start guide (`ModemType.quickStart`), if it has one.
- The program says "modem" on screen, never "TNC". What a driver writes itself should do the same.
- New names for most buttons and settings, below. The keys in `settings.json` are the same as before.

### Old and new names

What is written above, and older documents, have the names on the left. The recordings have them too, and the test rig knows which button is meant.

| Until 0.0.123 | Now |
|---|---|
| Menu **TNC** | Menu **Modem** |
| **Begin ARQ** | **Call (ARQ)** |
| **FEC/Monitor** | **Monitor (FEC)** |
| **Longpath?** | **Long path** |
| The **Connect** list | **Being called** |
| **App TX** | **Waiting to send** |
| **Dump traffic & CHO NOW!** | **Change over now!** |
| **CHO after traffic** | **Change over when sent** |
| **Canned CHO** | **Canned changeover** |
| **Disc. when finished** | **Disconnect when sent** |
| **Canned text disc.** | **Canned disconnect** |
| **Disconnect** under Emergency | **Disconnect anyway** |
| **Seize** | **Seize link** |
| **Wrap columns** | **Wrap lines after** |
| **XMIT enable on launch** | At each connect: **Switch XMIT Inhibit off** |
| **Display Startup** | At each connect: **Show the modem's startup text** |
| **Autoconnect** | When PactorRATT starts: **Connect to the modem** |
| **Listen on start** | When PactorRATT starts: **Open the FEC window once connected** |
| **Close FEC on ARQ** | When a link starts: **Close the FEC window** |
| **Only 1 ARQ window** | When a link starts: **Close older ARQ windows** |
| **Commit mode**, Line or Message | **Enter key**: **Sends the line**, or **Starts a new line, and Send sends all of it** |
| **Send all on CHO** | **Send what is still in Compose first** |
| **Suppress connect frames** | **Hide their calls to each other** |
| **Enable on-air reports** | **Show me on the list of stations on the air** |

## PTC-II control map

What the program sends, as recorded in `src/test/resources/ptc2-baseline`. All of it goes to the Pactor channel in CRC-Hostmode. Those with `#` are commands from the modem's main menu. The polls are left out: `G` on channel 255 ten times a second, and `G3` on 254, the status, when 255 lists it and once a second. That is what `STATUS 2` is for. A modem that never lists it is asked every time. `L` and `%T` after a changeover are left out too.

| Action | Sent |
|---|---|
| Connect | At the prompt: return, `LISTEN`, and `LISTEN 0` if it is on, `LOCK`, 63 settings read, then each line of `init.ini` that differs, such as `TXDELAY 4`, `TONES 4` unless `init.ini` has another, `ARX 0`, and `MAXERR 254` if the modem has 255, all read back, then `JHOST4`. A modem already in Hostmode gets `#DD` if it is sending, then `JHOST0`, first. In Hostmode: `%T` to check the channel, then only what isn't right already out of `I CALL` `#MYLEVEL n` `#PSKAMPL n` `#FSKAMPL n` `#BOX 0` `#REMOTE 0` `#CMSG 0` `#HCR 0` `#PDUPLEX 0` `#STATUS 2`, then `I` to read back. Listen is off first because a listening modem shows what it hears of others in the middle of its answers, and `599` in somebody's text was taken for a setting (2026-12-30). A modem that another program left in its Packet menu (`pac:`) gets `QUIT`. A locked modem shows none of its settings, so it gets `LOCK 0` before they are read, and `LOCK 1` last of all at the disconnect |
| Disconnect from the Modem menu, program exit | `#DD` if it is sending, the modem's own values for all it changed but Listen, `%L 0` if it is listening, `JHOST0`, then those are read at the prompt, and set there if one isn't right. Its own `LISTEN` comes after all the others. After a macro or Debug Monitor command that may have changed a setting, all 63 are read and compared. The same when `REMOTE` or `BOX` was on, because then the other station can change some |
| Listen on / off | `%L 1` / `%L 0`. The modem goes back to listening by itself after a link or FEC. During a call, and during the Morse ID (`CWID`) after a call or link, the driver waits with it until the modem is quiet: told so earlier, a real one says that it only listens, and cuts the next call short |
| Call | `C CALL`, with `!` in front for long path |
| Cancel a call, Abort, a call or FEC that failed | `#DD`, again every 2.5 s until the status shows that it is over: up to 4 times, or 8 for Abort |
| Send text | Text packets of up to 256 characters, CR line ends |
| Change over when sent, Canned changeover | The text if any, `%Q` |
| Change over now! | `%C`, `%Q` |
| Disconnect when sent, Canned disconnect | The text if any, `D` |
| Disconnect now, Disconnect anyway, close or exit during a link | `%I` if IRS, `%C`, the sign-off if any, `D` |
| Seize link | `%I` |
| After a changeover | `L` and `%T` once a second until the other station has the link: how much waits in the modem, and how many characters are confirmed. `%C` if the other station took the link first and nothing but the changeover is left. `%Q` again, twice at most, if the link was handed straight back. [Why](PTC-II_Plan.md#when-both-stations-change-over-at-once) |
| FEC and CQ | `#U *times`, `#U mode`, the text once the status shows FEC, `#D` |

**`TONES` 4** (since 2026-12-28, all seven SCS drivers). A new PTC has 0, and no link goes to Pactor-III with that. SCS recommends 4, which is also what most stations use. It puts the signal 1500 Hz above the dial (USB), 200 Hz higher than 0 does and 710 Hz below a PK-232's. Another value from the settings editor counts instead. A firmware that doesn't take 4 keeps its own, with a line in the log. Both PTCs here have 4 themselves, and took it and linked with it in `on-air-tones`.

## PK-232 control map

What the program sends, taken from the recordings in `src/test/resources/pk232-baseline`, except for connecting and disconnecting, which are newer than those. `OP` polls are left out.

| Action | Sent |
|---|---|
| Connect | Autobaud `*`, Host Mode entry if needed, `AE6` and four `MM`, all settings read, `ML` and `Mf` with the user's callsigns, those set that aren't right already and each read back, `Pt`, `XOY` if **Switch XMIT Inhibit off** is ticked, the `[COMMANDS]` lines, then `Mf` (and `ML` if that is empty) and `XO` to read back. More in [Alpha_Init_Sequence.md](Alpha_Init_Sequence.md) |
| Disconnect from the Modem menu, program exit | `TC`, `RC` if `OP` shows a call, link or FEC, up to 4 rounds. Then the TNC's own value for each setting that was changed except the two callsigns, `HON` |
| Listen on / off | `PN` / `Pt` |
| The end of a link in which text was sent | `TC`, because a TNC keeps what it hasn't sent and sends it to the next station. Not after an abort, which has a `TC` already |
| Call | `PG` + callsign, with `!` in front for long path |
| Cancel a call | `TC`, `RC`, up to 4 rounds until `OP` shows that it is over, then `PN` if Listen is on |
| A call or FEC that failed, if `OP` shows that the TNC is in it | `TC`, `RC`, the same way |
| No answer, Listen on | `PN`, once the TNC gives up |
| Send text | Channel 0 data, CR line ends, 330 characters a block |
| Change over when sent | Compose text if any, then `$1A` in a block of its own |
| Change over now! | `TC`, `$1A` |
| Canned changeover | Canned text + `$1A` in one block |
| Disconnect when sent | Compose text if any, then what is waiting to be sent + `$04` in one block |
| Disconnect now | `TC`, `$04` |
| Canned disconnect | Canned text + `$04` in one block |
| Disconnect anyway | `AG` if IRS, `TC`, `$04` |
| Close the window, Disconnect | `AG` if IRS, `TC`, `de CALL SK` + `$04` in one block |
| Exit during a link, Disconnect | `AG` if IRS, `TC`, `$04` |
| Seize link | `AG` |
| Abort | `TC`, `RC`, up to 10 rounds until `OP` shows the link or FEC is down |
| First connect to new firmware | After the setup: `XO`, `XON` if transmitting was allowed, `PH0` if compression is on, `PD1,3`, 32 random characters + `$04`, `PH1` again, then `XOY` once the TNC has left FEC |
| FEC and CQ | `PD`, `PD1,1` (Fast) or `PD2,2` (200 baud), then text + `$04` in one block. Without the PD bug, `PD` or any `PDn,x` |
| After a link or FEC, Listen on | `PN` if the TNC is in standby. A station that was called while listening goes back by itself |
| XMIT Inhibit on / off | `XON` / `XOY` |
| Mailbox check / turn off | `TL` when an ARQ window opens / `TLN` |
| Every 15 seconds while connected | `OP`. After no answer also `GG` |

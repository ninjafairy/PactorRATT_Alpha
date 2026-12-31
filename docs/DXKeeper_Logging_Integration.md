# DXKeeper logging integration

Research and design notes, 2026-12-21. The Log QSO button, the DXKeeper window, and the sender are built, and [section 12](#12-what-is-built) lists them. One contact was logged from the finished window to a real DXKeeper. The connection was first tested the same day against DXKeeper 18.7.7 with a small stand-alone program. [Section 11](#11-check-on-a-real-dxkeeper) has the results and what is still open.

## 1. Summary

PactorRATT can log contacts to DXKeeper over a local TCP connection using plain Java, with no new library. PactorRATT connects to DXKeeper's port (52001 by default), sends one text message containing an ADIF record, and closes.

Three facts shape the design:

1. **DXKeeper never confirms.** It closes the connection within milliseconds and sends nothing back, whether it logs the contact or rejects it. PactorRATT can know that it delivered a contact, not that DXKeeper logged it. The screen should say "Sent to DXKeeper", never "Logged".
2. **DXKeeper does not check for duplicates on this path.** Sending twice logs twice, so PactorRATT must never resend on its own after any bytes went out.
3. **Connecting without sending can jam DXKeeper's port.** A "test connection" button that only opens and closes the port would break logging until DXKeeper is restarted. This comes from another program's bug report and was not tried here.

The operator chose not to keep a second copy in PactorRATT, so the log window stays open until a contact is delivered.

### Decisions made

| Topic | Decision |
|---|---|
| Choosing a logger | A dropdown under **Settings → Program…**: None or DXKeeper. With None, **Log QSO** is disabled |
| Window | Each logging program gets its own, because the fields and formats are its own |
| Fields | Call, Name, QTH, Mode, TX freq (MHz), Begin, End, Sent, Received, TX band, Power. No Entity: DXKeeper works out the country |
| Times | Shown and typed in local time, sent in UTC |
| End | When the ARQ link ended, or now if it is still up |
| Reports | Blank, and left out of the message when blank |
| Power | Starts with the last power logged |
| Name | From the buddy list. DXKeeper is not asked to look anything up |
| Copy kept by PactorRATT | None |
| Unlogged contacts | No reminder |
| Frequency | The main window's field when the log window opens. CAT control comes later and feeds the same field |

### Scope documents

[`PtRa_specification.md`](../PtRa_specification.md) §2.2, [`ARCHITECTURE.md`](ARCHITECTURE.md), and [`project_brief.md`](../project_brief.md) used to rule out all network logging. They now rule out online services only, and allow a logging program on the same PC.

## 2. How sure each fact is

| Tag | Meaning |
|---|---|
| **[Spec]** | DXLab's own protocol document or help pages |
| **[Author]** | A forum post by Dave AA6YQ, who writes DXKeeper |
| **[Field]** | Another program's code or bug report. Real, but one case |
| **[Tested]** | Seen on DXKeeper 18.7.7 on 2026-12-21. One PC, one version |
| **[Open]** | Not confirmed. Listed in section 11 |

## 3. The DXKeeper interface

### Connection

| Item | Value |
|---|---|
| Transport | TCP. DXKeeper is the server **[Spec]** |
| Port | Base Port + 1. Base Port defaults to 52000, so DXKeeper listens on **52001** **[Spec]** |
| Where it is set | DXKeeper → Configuration → Defaults tab → Network Service panel. After a change, click **Restart** **[Spec]** |
| Same PC | `127.0.0.1` |
| Another PC | Works by IP address **[Author]**. The other PC's firewall must allow it. There is no login and the text is not encrypted, so use it only on a trusted network |
| Network reach | DXKeeper listens on all of the PC's network addresses, not only `127.0.0.1` **[Tested]** |
| Administrator | Works when DXKeeper runs as administrator and the sender does not **[Tested]** |
| After each command | DXKeeper closes its port and opens it again **[Spec]** |
| Processing | Log commands go into a queue and are handled about 250 ms after arrival when nothing is ahead of them **[Author]** |

The author recommends TCP over UDP for logging, because UDP can lose or repeat a message **[Author]**.

### Message format

Every message is two fields in ADIF style, `<name:length>value`. The first is the command, and the second holds all the parameters **[Spec]**.

| Command | Use | DXKeeper version |
|---|---|---|
| `externallog` | Log a contact, with options. **Use this one** | 14.8.3 or later |
| `log` | Log a contact, no options. The author calls it deprecated but says it will stay supported | 7.2.2 or later |
| `check` | Show all contacts with one callsign in DXKeeper's own window | 16.7.6 or later |
| `deleteqso` | Delete a contact matched by call, date, and time. DXKeeper's own delete-confirmation options apply | 13.4.5 or later |

`eqsllog`, `lotwlog`, and `eqsllotwlog` also exist. `externallog` options replace them.

A complete `externallog` message for a PACTOR contact. It is one line with no line ending; it is wrapped here only for reading:

```text
<command:11>externallog<parameters:268><ExternalLogADIF:211><CALL:4>W1AW
<QSO_DATE:8>20261221<TIME_ON:6>013205<QSO_DATE_OFF:8>20261221<TIME_OFF:6>015140
<FREQ:7>14.0685<BAND:3>20M<MODE:3>PAC<RST_SENT:3>599<RST_RCVD:3>599
<STATION_CALLSIGN:6>N0CALL<COMMENT:10>PACTOR ARQ<EOR>
<DeduceMissing:1>Y<QueryCallbook:1>Y
```

### Length rules

Lengths must be exact. Wrong lengths are the most common mistake in the forum threads. With both lengths one too short, DXKeeper lost the end of `<EOR>` and rejected the contact. With both one too long, it still logged it **[Tested]**.

- `ExternalLogADIF` counts every character of the ADIF record, **including `<EOR>`**.
- `parameters` counts everything after its own `>`, starting with `<ExternalLogADIF:`.
- Always compute the lengths in code.
- Send only plain ASCII (characters 32–126). ADIF text fields allow nothing else, and it makes the character count and the byte count the same. Convert `é` to `e`, line breaks to spaces, and anything else to `?`.

These rules reproduce the author's worked example exactly (187 and 341) and the `log` example in the current spec (170). The current spec's own `externallog` example counts one character short of its stated lengths when copied out of the PDF (278 against 279). Use the forum example as the unit test, not that one.

### Options for `externallog`

Each is sent as `<Name:1>Y` **[Spec]**.

PactorRATT sends none of these. The last column is the original suggestion.

| Option | Effect | Suggested |
|---|---|---|
| `DeduceMissing` | Fill in country, zones, and similar from the callsign | On |
| `QueryCallbook` | Fill in name, QTH, and grid from the callbook chosen in DXKeeper | On |
| `CheckOverrides` | Apply DXView's override list | Leave out |
| `UpdateeQSL`, `UpdateLoTW` | Refresh whether the station uses eQSL or LoTW | Leave out |
| `UploadeQSL`, `UploadLoTW`, `UploadClubLog`, `UploadQRZ` | Publish the contact to that service | **Leave out** |

In the test, country, prefix, and continent were filled in with no options sent. Adding `DeduceMissing` and `QueryCallbook` did no harm but changed nothing for the one call tried, W1AW: no name, QTH, grid, or zones appeared **[Tested]**. DXView was not installed on that PC and its callbook setup was not checked, so other setups may differ.

Uploads publish the contact to outside services, and DXKeeper already has its own controls for that. If Auto upload is on in DXKeeper for Club Log or QRZ, DXKeeper uploads whether or not PactorRATT asks **[Spec]**.

### What DXKeeper does with the record

- If `QTH` ends in a US state's two letters, DXKeeper also fills in the state and ARRL section. A test QTH ending in "me" became Maine **[Tested]**.
- Fields that are not on its [Log Items page](https://www.dxlabsuite.com/dxkeeper/Help/Items.htm) are ignored **[Spec]**.
- Missing station callsign, operator, owner, TX power, and default myQTH ID are filled from DXKeeper's settings **[Spec]**. Operator, owner, and TX power were seen to fill in **[Tested]**.
- A missing signal report is left blank, a missing band is worked out from the frequency, and a missing end time is set to the start time **[Tested]**. A missing mode or frequency was not tried. PactorRATT should always send all of these.
- **No duplicate check** is made on contacts received over TCP **[Spec]**. The same contact sent twice was stored twice, and `deleteqso` then refused to remove either copy **[Tested]**. The operator has to delete a duplicate by hand in DXKeeper. File imports can be checked for duplicates.
- A missing or invalid callsign or date brings up a message in DXKeeper, not in PactorRATT **[Spec]**. With no callsign, or no `<EOR>`, DXKeeper rejected the record and added it to `ErrorLog.txt` in its program folder. The first rejection also brought up a box, "Received ADIF record … could not be logged" **[Tested]**.
- While that box is open, DXKeeper still logs good contacts. Further bad ones went into `ErrorLog.txt`, but the box on screen did not change **[Tested]**.
- A message that is not in the format above is discarded **[Author]**.
- Errors go to DXKeeper's Server Log: Network Service panel → **Display Log**. **Log all transactions** records every incoming request there, which is the best tool for testing **[Spec]**.

### Lessons from other programs

- **Nexus** opened the port to see whether DXKeeper was there and closed it without sending. DXKeeper's Network Service then showed as closed and did not recover, and dozens of contacts piled up unsent. The fix was to connect only when there is something to send **[Field]**.
- **GridTracker's** author reported a refused connection when logging again right after a first contact, then put the report down to a user error. DXKeeper does close and reopen its port after each command, so leave a gap between contacts anyway **[Field]**. No refusal was seen on 18.7.7, even with no gap **[Tested]**.
- **NetLogger-Sync** waits 2 seconds for a reply and treats silence as success. Its notes say that leaving off `<EOR>` made DXKeeper drop the contact with no error **[Field]**. Version 18.7.7 does show an error **[Tested]**.

## 4. What PactorRATT sends

`DxKeeper.record` builds this. A blank field is left out.

| ADIF field | Source | Notes |
|---|---|---|
| `CALL` | Call | Upper case. ` via long path` is taken off the window's title call |
| `QSO_DATE`, `TIME_ON` | Begin | **UTC**, `YYYYMMDD` and `HHMMSS` |
| `QSO_DATE_OFF`, `TIME_OFF` | End | UTC. The date is sent too, since links can cross midnight UTC |
| `FREQ` | TX freq | **MHz**, with a period as the decimal point on every PC |
| `BAND` | TX band | Follows the frequency. See section 6 |
| `MODE` | Mode | `Pactor` is sent as `PAC`. Anything else is sent as typed, in upper case |
| `RST_SENT`, `RST_RCVD` | Sent, Received | |
| `NAME`, `QTH` | Name, QTH | Accents are dropped, since ADIF allows only plain ASCII |
| `TX_PWR` | Power | Left out when blank, so DXKeeper's default applies |
| `STATION_CALLSIGN` | `bareCallsign()`: the TNC's callsign for Pactor, else the saved one, without `/P` and the like | Not a field on the window. `N7ML/P` and `ZL/K6RFK` are logged as `N7ML` and `K6RFK`, as the owner decided on 2026-12-30 |

**Mode.** `PAC` is right for the PK-232. ADIF lists `PAC2`, `PAC3`, and `PAC4` as submodes, and none of those apply to 100/200 baud PACTOR. DXKeeper's stock mode list includes `PAC`, so users need no setup for it, unless they replaced that list with a custom `Modes.txt` that leaves it out **[Spec]**.

Long path and a comment were in the first design and are not sent.

## 5. Capturing the contact

- **Begin** is set when the ARQ window's session becomes active, at `$50 CONNECTED`. The transcript's timestamps are not used: they are off by default and have no seconds.
- **End** is set the first time the session becomes inactive. `markArqDead` does that for a normal disconnect, a timeout, a lost serial port, and the OPMODE fallback.
- Both are kept as a `java.time.Instant`. A time the operator doesn't edit is sent exactly, even in the hour that repeats when clocks go back.
- A window that never had a link, such as FEC or a preview, starts with a blank Call and Begin.
- **Log QSO** is not in `controlButtons`, so it works while receiving and after the link ends.
- The log window has no owner window. With **Close older ARQ windows** on, a new link closes the old ARQ window without asking, and a half-filled log window must survive that.
- It never blocks the program, so a contact in progress can go on.

## 6. Frequency

### Built: manual entry

The field is a row of its own on the main window, `FrequencyRow` in `ui`. The rules are in the `radio` package.

- The unit is a choice under **Appearance** in the settings, kHz or MHz. It is never guessed from the number. The value is always kept in kHz.
- The range is 1 to 500 MHz. A number typed in the wrong unit is then always out of range, so it is refused.
- The band shows beside the field (`20M`), or a dash outside the ham bands.
- Only a period is accepted as the decimal point. Commas are refused.
- In MHz a second period is left out, here and in Log QSO: `14.088.37` is 14.08837. In kHz it is refused.
- The last value is remembered between runs.
- It is the radio's dial frequency, with no offset for the TNC's audio tones.

Log QSO reads this field when its window opens, not when the link started. If the operator retunes first, TX freq has to be corrected by hand. A remembered frequency can also be out of date, and nothing warns about it.

| Band | ADIF range (MHz) | DXKeeper's stock range, where different |
|---|---|---|
| 160M | 1.8–2.0 | |
| 80M | 3.5–4.0 | |
| 60M | 5.06–5.45 | 5.3305–5.405 |
| 40M | 7.0–7.3 | 7.000–7.350 |
| 30M | 10.1–10.15 | |
| 20M | 14.0–14.35 | |
| 17M | 18.068–18.168 | |
| 15M | 21.0–21.45 | |
| 12M | 24.89–24.99 | |
| 10M | 28.0–29.7 | 28.000–29.900 |
| 6M | 50–54 | |
| 2M | 144–148 | |

`HamBand` holds the ADIF ranges above, plus 4M, 1.25M, and 70CM.

DXKeeper flags contacts outside its own ranges **[Spec]**. Outside the ADIF ranges, the log window leaves TX band blank and still allows the entry.

### Later: CAT control

`AppController.frequency()` returns the current frequency, or null when none was ever entered. Logging reads only that, so it does not change when CAT arrives. Operator changes all go through `AppController.setFrequency`, which is where CAT will send from. A change reported by the radio needs its own path, or it would be sent straight back.

For DXKeeper users, the easiest CAT source is **DXLab Commander**, which already controls the radio and shares the frequency over TCP. PactorRATT would not need a second connection to the radio.

| Item | Value **[Spec]** |
|---|---|
| Port | Base Port + 2, default **52002**. Needs Commander 10.3.9 or later |
| Request | `<command:12>CmdGetTXFreq<parameters:0>` |
| Reply | `<CmdTXFreq:10>14,011.500` |
| Units | **kHz**, with commas for thousands. ADIF wants MHz, so remove the commas and divide by 1000 |
| Not known yet | `<CmdTXFreq:4>.000`. Treat as unknown, never as 0 |

Unlike DXKeeper, Commander does reply. Hamlib's `rigctld` and flrig are common alternatives for people who don't use DXLab. They were not researched here.

## 7. Saving and sending

### Three possible results

| Result | How it happens | What the operator sees |
|---|---|---|
| **Sent** | The whole message was written | The log window closes, and the notice line says `Sent to DXKeeper: W1AW.` |
| **Not sent** | The connection was refused or timed out | The log window stays open with its fields. Pressing **Log** again is safe |
| **Unknown** | The connection broke during or after writing | The log window stays open and says to look in DXKeeper first |

After **Sent** or **Unknown**, sending a contact with the same call and Begin asks first, until PactorRATT exits.

### Rules for the sender

The code is `DxKeeper.send`.

- Connect only with a complete message ready, then write it at once.
- Use one connection per contact. No gap is needed between contacts **[Tested]**.
- After writing, wait up to 5 seconds for DXKeeper to close the connection, then close.
- Use a thread of its own. Never run it on the Swing event thread, and never take `hostIoLock`. A slow DXKeeper must not delay the TNC.
- Check the call, mode, frequency, times, and power before sending. A bad record brings up an error box in DXKeeper while PactorRATT still shows "Sent".
- Write each message and result to the debug log.

### Testing the connection safely

Not built. There is no "are you there" command. A **Test** button could send `check` with the operator's own callsign: `<command:5>check<parameters:6>N0CALL`. It logs nothing, but it does change which contacts DXKeeper is showing, and it needs DXKeeper 16.7.6 or later. The tooltip should say both.

This worked with a call that was in the log and with one that wasn't. Neither added a contact or caused an error **[Tested]**. With a call that isn't in the log, DXKeeper's list looks empty until the operator clears the filter.

## 8. The ADIF file

**Not built.** The operator chose not to keep a copy in PactorRATT. These notes are kept in case that changes.

One file, `config/pactorratt-log.adi`, that PactorRATT only ever adds to. It is written whether or not DXKeeper is in use, so it also serves people with any other logging program.

- Start a new file with a header: `ADIF_VER` 3.1.5, `PROGRAMID` `PactorRATT_Alpha`, `PROGRAMVERSION`, then `<EOH>`.
- Write each contact as one line ending in `<EOR>`, using the same code that builds the DXKeeper record.

**If contacts never reached DXKeeper**, import this file with DXKeeper's Import QSOs tab. Turn on **Check Duplicates on Import** with a range of 0 minutes. Contacts already sent have the same start time, so DXKeeper skips them. This works only because both copies carry the same `TIME_ON`, so never round it in one and not the other.

**Uninstalling can delete it.** The launcher carries `config\` forward through updates and rollbacks. Choosing **Remove everything** when uninstalling deletes it, though, and a contact log is worth more than settings are. Either let the user choose the folder, or ask the launcher project to mention the log in that question.

## 9. Looking things up in DXKeeper

**Not built.** The TCP interface can't return data. `check` only changes DXKeeper's own window. These are the choices:

| Option | What you get | Cost | Verdict |
|---|---|---|---|
| **PactorRATT's own log and buddy list** | Last contact and name, for contacts made in PactorRATT | Small. Reads a file that already exists | **Do first** |
| **`check` command** | Full history, in DXKeeper's window | Small. Same sender code | **Do first**, as a "Show in DXKeeper" button |
| **Import an ADIF export from DXKeeper** | Full history inside PactorRATT, as of the last export | Medium. Needs an ADIF reader. The user must export again to refresh | Good second step |
| **DDE `LookupResults`** | Live call, name, QTH, grid, and last contact | High. Java has no DDE, so it needs a native-code library. Windows and same PC only | Only if live data is worth it |
| **Read DXKeeper's `.mdb` file** | Everything, live | High. Needs the Jackcess library. Depends on DXKeeper's private file layout | Avoid |

**DDE.** This is the interface DXLab provides for lookups. DXKeeper 8.4.3 added a `LookupResults` value that holds the callsign, name, QTH, and previous contacts after a Lookup command, and 8.4.6 added the grid **[Spec]**. The exact command text is only in the source of DXLab's `DXLabTest` sample, which was not downloaded for this research. The likely Java route is JNA. Build a small stand-alone test before committing to it.

**The `.mdb` file.** DXKeeper logs are Microsoft Access files. Jackcess can read them without Access, and its FAQ says read-only use won't corrupt the file. It also warns that reads can fail or return bad data while another program is writing, and DXKeeper normally has the log open.

## 10. Other logging programs

Every program below accepts an ADIF record. To add one: add it to `LoggingProgram`, give it a window of its own, and add a case to `ConnectionWindow.logQso`. If it takes ADIF, move the record builder out of `DxKeeper` then.

| Program | How it takes a contact | Confirms? | Worked-before lookup |
|---|---|---|---|
| **DXKeeper** | TCP 52001, `externallog` | No | Not over TCP |
| **N3FJP** | TCP 1100, `<CMD><ADDADIFRECORD><VALUE>…<EOR></VALUE></CMD>` plus CR LF. The user turns on "TCP API Enabled" | None documented for this command | Yes, `SEARCH` |
| **Log4OM 2** | UDP to an inbound connection of type `ADIF_MESSAGE`. The user picks the port **[Field]** | None found | Yes, `WorkedBefore` in its remote control interface |
| **HRD Logbook** | UDP 2333, through QSO Forwarding | None found | None found |
| **Wavelog** | HTTPS `POST` to `/api/qso` with an API key | It is a web API, so a reply is expected. Format not checked | Yes, `/api/private_lookup` |

- After DXKeeper, **N3FJP** is the closest fit. It is also TCP with text messages.
- **UDP programs can't report a failure.** If the logger is closed, the contact is simply gone. The ADIF file matters even more there.
- **Wavelog** needs an API key, which is a password. It should not sit in plain text in `settings.json`.
- HRD's VarAC article has users add VarAC's modes to HRD first. `PAC` may need the same.

## 11. Check on a real DXKeeper

Tested on 2026-12-21 against DXKeeper 18.7.7 on Windows 10, on the same PC, starting from an empty log. Results were read from copies of the log file and from `ErrorLog.txt`.

| # | Question | Result |
|---|---|---|
| 1 | Does a PACTOR contact log correctly? | **Yes.** Mode `PAC`, frequency, reports, comment, and long path were all stored as sent. A contact crossing midnight UTC kept both dates |
| 2 | Does DXKeeper send anything back? | **No.** It closes about 1 to 40 ms after the message is written, with no data |
| 3 | What does the sender see when a record is rejected? | **The same as success**, so the close can't be used as a confirmation |
| 4 | How short can the gap between contacts be? | **No gap needed.** Tried 1000, 500, 250, 100, and 0 ms. All eight contacts were logged |
| 5 | What happens without `DeduceMissing` and `QueryCallbook`? | **Partly answered.** Country, prefix, and continent are filled in anyway. The options changed nothing for W1AW on this PC. Repeat with a working callbook |
| 6 | Is there an on/off setting for the Network Service? | **Probably not.** The help installed with 18.7.7 describes only Base Port, Default, Restart, Display Log, and Log all transactions. The panel itself was not looked at |
| 7 | Is a missing `BAND` filled in from `FREQ`? | **Yes.** 7.0755 became 40M |
| 8 | Is `check` a safe test? | **Yes.** It only changes which contacts DXKeeper shows |
| 9 | Does importing `pactorratt-log.adi` skip contacts already sent? | **Not needed now.** PactorRATT keeps no file to import |
| 10 | Which DXKeeper versions do users have? | **Open.** 18.7.7 here. `externallog` needs 14.8.3 or later |
| 11 | What happens when DXKeeper is closed? | **The connection is refused at once** and nothing is sent. This is the **Not sent** case in section 7, so sending again later is safe |
| 12 | Does `deleteqso` work? | **Yes, for a contact logged once.** It matched on call, date, and start time, and asked for no confirmation on this PC. Deletes are queued and took about 6 seconds each. If two contacts match, DXKeeper deletes neither and opens its Server Log window with an error |

Also not tried:

- Opening the port without sending anything, since it may need a DXKeeper restart to recover.
- Automatic uploads, and logging from another PC.

For later tests, use a **separate, empty DXKeeper log**, with **Log all transactions** on and automatic uploads off.

## 12. What is built

| Part | Where |
|---|---|
| Logging program dropdown | `ProgramSettingsDialog`, `LoggingProgram` |
| **Log QSO** button on the FEC and ARQ windows | `ConnectionWindow` |
| DXKeeper's log window | `DxKeeperLogWindow` |
| One contact, and reading and showing local times | `Contact`, `ContactTime` |
| Message and sender | `DxKeeper` |
| Settings `loggingProgram` (default `none`) and `logPower` (default blank) | `AppConfig`, `KnownSettings`, both `SILENT` |

The host and port are fixed at `127.0.0.1` and 52001. Someone who changed DXKeeper's Base Port, or runs it on another PC, can't log yet.

Tests cover the whole message and its lengths, ASCII clean-up, a PC set to another region, a contact that crosses midnight UTC, a stand-in server that accepts, refuses, and hangs up, local time entry, and the settings. The windows were also driven against a stand-in server by a program kept outside the project.

One contact was also sent from the Log QSO window to DXKeeper 18.7.7 and read back from its log. Every field was stored as typed, `é` became `e`, and local times arrived as the right UTC times **[Tested]**. It has not been tried after a real on-air link.

## 13. Possible next steps

- A setting for DXKeeper's Base Port, or for another PC.
- "Show in DXKeeper" with the `check` command (section 9).
- CAT control for the frequency (section 6).

## 14. Sources

All read on 2026-12-21. **[Tested]** results come from the tests in section 11.

**DXLab**

- [DXKeeper TCP/IP directives](https://www.dxlabsuite.com/dxkeeper/DXKeeper%20TCPIP%20Messages.pdf), version 7, 2026-07-01. The main reference
- [Commander TCP/IP messages](https://www.dxlabsuite.com/commander/Commander%20TCPIP%20Messages.pdf), 2019-07-11
- [Interoperation overview](https://www.dxlabsuite.com/Interoperation.htm), which links both documents and `DXLabTest`
- [Port assignments](https://dxlabsuite.com/dxlabwiki/IP_Ports)
- DXKeeper help: [Log Items](https://www.dxlabsuite.com/dxkeeper/Help/Items.htm), [Configuration](https://www.dxlabsuite.com/dxkeeper/Help/Configuration.htm) (Network Service, modes, bands), [Import](https://www.dxlabsuite.com/dxkeeper/Help/Import.htm) (defaults and duplicates)
- DXKeeper [enhancements](https://www.dxlabsuite.com/dxkeeper/enhancements.htm) and [defects](https://www.dxlabsuite.com/dxkeeper/defects.htm) lists, used for version numbers

**Posts by DXKeeper's author**

- [Length counting, worked example, and logging from another PC](https://groups.io/g/DXLab/topic/logging_across_multiple/93000654), 2022
- [`log` deprecated but supported, and TCP over UDP](https://groups.io/g/DXLab/topic/greencube_terminal_tcp_log/104278130), 2024
- [Queue and the 250 ms delay](https://hamapps.groups.io/g/Support/topic/unable_to_log_to_dxkeeper/83795010), 2021

**Other programs**

- [Nexus issue 612](https://github.com/kd9taw/Nexus/issues/612): the jammed port, 2026-12
- [GridTracker's author on the DXKeeper connection](https://groups.io/g/DXLab/topic/dxkeeper_tcp_message_format/32423426), 2019
- [NetLogger-Sync](https://github.com/MikeWills/NetLogger-Sync), a working `externallog` client (MIT license)
- [N3FJP API](https://www.n3fjp.com/help/api.html)
- [Log4OM remote control interface 1.1](https://www.log4om.com/l4ong/usermanual/RemoteControlInterface_1_1.pdf). For contact input, only third-party pages could be read: [Wavelog's Log4OM setup](https://docs.wavelog.org/user-guide/integrations/log4om/) and [a user's post](https://groups.google.com/g/sdc-ut4lw/c/9djX9NWIk7Y)
- HRD: [QSO Forwarding](https://support.hamradiodeluxe.com/support/solutions/articles/51000052684) and [logging from VarAC](https://support.hamradiodeluxe.com/support/solutions/articles/51000354507-how-to-log-from-varac-to-logbook-)
- [Wavelog API](https://docs.wavelog.org/developer/api/)

**Standards and libraries**

- [ADIF 3.1.5](https://adif.org/315/ADIF_315.htm)
- [Jackcess FAQ](https://jackcess.sourceforge.io/faq.html)

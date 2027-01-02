# PTC-II driver and FEC rework: plan

Approved 2026-12-22. Part 1 is built and proven on two real PK-232s. Custom FEC has only run on the simulated patched TNC. The owner has proven the patch itself and wants no further test. Part 3, the driver, is built. Everything it can do without another station is proven on the real PTC-II: connecting, settings, restoring, FEC, and calls that nobody answers. Part 4 is proven too, with a PTC-II and a PTC-IIe over the crossover cable. Of part 5, both manuals and the version number are left.

The SCS PTC-II becomes the second modem, in its own driver package, as [`Modem_Driver_API.md`](Modem_Driver_API.md) describes. FEC is reworked first, because both modems need it.

**Done means:** the PTC-II does what the PK-232 does (calls, chat, changeover, disconnect, abort, Listen, FEC, CQ), proven on two PTC-IIs over an audio cable.

## Rules

Decided by the owner:

1. **Hostmode.** The driver reads all the modem's settings in terminal mode, then enters Hostmode. A modem that is already in Hostmode is taken out of it first, read, and put back. Terminal mode is only for reading: every change goes through Hostmode. Once connected, the driver leaves Hostmode only on program exit and **Modem → Disconnect**.
2. **No branching on the modem.** Nothing about SCS outside `modem.ptc2`. The build check gets SCS commands and words too.
3. **Restore.** Whatever the driver changes on the PTC-II is put back on exit and on Disconnect, the audio levels included. The one exception is the FEC repeat count, which can't be read and is left as it is.
4. **Firmware.** Every PTC-II is taken to run the latest firmware, 4.1. No code for older ones.
5. **No Pactor-III without a license.** The options are hidden and the modem is held at Pactor-II, so no trial connects are used.

## 1. FEC rework (PK-232 first, no new hardware)

FEC is a **mode** and a **repeat count**, on both modems. Each driver says what it can do, and the program builds the controls from that.

| Modem | FEC window |
|---|---|
| PK-232 with the PD bug | Fast, Normal, 200 baud, as today |
| PK-232 without it | Normal, Custom |
| PTC-II | Normal, Custom |

- **Normal** is 100 baud, sent twice, so every Pactor station can read it.
- **Custom** shows the current choice beside it, such as `P-II 200, long, x3`. A button opens the popup. The choice is kept for each modem.
- **The popup** offers only what works together, and says who can read it.

| Choice | PK-232 | PTC-II |
|---|---|---|
| Level | Pactor-I | Pactor-I, II, and III with a license |
| Speed | 100, 200 | I: 100, 200. II: 100, 200, 400, 800. III: speed level 1 to 6 |
| Cycle | none | Short or long, for II and III |
| Sent | 1 to 5 times | 1 to 5 times |

- **CQ** has its own Normal or Custom, chosen in the CQ editor and kept for each modem. A PK-232 with the bug gets its three options there.

**PD bug check.** The check that is a Dev Tool today also runs by itself, when a PK-232 connects whose fingerprint has no saved result:

1. A message says what is about to happen, and that a radio keyed by VOX would transmit, because audio still goes out. The check waits for OK.
2. XMIT Inhibit goes on, the check runs (4 s with the bug, 12 s without), and XMIT Inhibit goes back to what it was.
3. The result is saved with the fingerprint, in a file of the driver's own. If the program ends in the middle, the next connect turns XMIT Inhibit off again. An unclear result isn't saved. The three options are used, and the check runs again at the next connect.

It stays in Dev Tools too, where it can be run again and replaces the saved result.

*Proof:* all 43 recorded scenarios still match on both PK-232s, plus a new one for the first connect. The patched path is tested on the simulated TNC, and on real hardware if a patched TNC is at hand.

*Done 2026-12-23,* with each TNC as station A in turn. Both TNCs (v7.0a and v7.2) have the bug. The owner's patched TNC kept its old date, so the check run by hand from Dev Tools has to replace the saved result. `PdCheckTest` covers that.

## 2. First contact with a PTC-II

Done 2026-12-22 on one PTC-II (firmware 4.0, BIOS 2.08, no Pactor-III license), with no radio and no cable. The recordings are in `src/test/resources/ptc2-first-contact`, made with `src/test/ptc2/ptc2_probe.py`.

| Question | Answer |
|---|---|
| Getting into CRC-Hostmode | Enter, wait for `cmd:`, then `JHOST4`. The modem needs nothing else. The checksum and framing are as in the manual |
| A modem that is already in Hostmode | Answers at once. `JHOST0` and Enter bring back `cmd:`, and `JHOST4` works again after that |
| Which channel is Pactor on? | The only one that answers `%T`. It was 31 here, not the default 4 |
| Starting FEC | `#U *count`, then `#U mode`. Both in one command (`#U 1*2`) are ignored |
| Does the count work? | Yes. The same text took 7.0, 16.2 and 24.3 s for 1, 2 and 3 |
| Ending FEC | `#D` sends the rest of the text, then stops. `#DD` stops at once. Plain `D` is refused ("CHANNEL NOT CONNECTED") and **leaves it transmitting** |
| CTRL-D in the text | Sent as text. It doesn't end anything |
| **Reading stored values** | **Not possible in Hostmode.** Every `#` command gets "ok", even a made-up one, and never a value or an error |
| **Reading settings before Hostmode** | **Works.** At `cmd:`, a command without a value shows the present one. 63 settings take 1.3 s, and read the same whether the modem started in terminal mode or in Hostmode |
| Pactor-III modes 30 to 41 | Not tried here, because this modem has no license. The owner tried Pactor-III FEC and a Pactor-III link on 2026-12-23 with a licensed PTC-II, and both work |

**Reading stored values, what was tried** (2026-12-22): `#` commands on every likely channel, with and without a value, and with the Hostmode extension on. Every channel polled for a late answer, the monitor channel with everything switched on. Extension levels above 1, which this firmware refuses. SCS's manuals for the PTC-II family and the P4dragon don't mention `#`, and LinBPQ's source says of it "there isn't a response". SCS's [note on firmware 3.2](http://web.archive.org/web/20150307025927/http://www.scs-ptc.com:80/pactor/firmware/firmware-update-information-3.2/view) mentions Hostmode improvements that programmers can ask SCS about. Nobody has asked yet. What Hostmode can read is in the next table.

### The two kinds of command

SCS built its Hostmode on WA8DED's, and the [WA8DED guide](https://www.ir3ip.net/iw3fqg/doc/wa8ded.htm) explains how that one works. The PTC-II takes two kinds of command, checked on the modem on 2026-12-22:

| | Hostmode's own commands | Terminal commands sent with `#` |
|---|---|---|
| Examples | `I`, `%L`, `M` | `#PSKA`, `#MYLevel`, `#U` |
| Setting a value | Yes (tried with `M`) | Yes (tried with `#U`, `#PSKAMPL` and `#FSKAMPL`) |
| Reading it back | Yes: send the command without a value | No |
| A mistake | Reply code 2, with the reason | Reply code 0, as if it worked |

`PSKA`, `FSKA`, `MYLevel`, `Box`, `REMote` and the license have no command of the first kind, so Hostmode can't read them. The driver reads them in terminal mode, before Hostmode. Setting `PSKA` and `FSKA` with `#` takes effect: the new values showed in terminal mode afterwards.

**What is read in terminal mode:** the list is `SETTINGS` in `ptc2_probe.py`. It holds only main menu commands that show their setting and do nothing else. Left out:

- **Commands that act at once** when sent without a value, such as `Connect`, `BAUdot`, `CWTerm`, `RESTart` and `Unproto`.
- **The FEC repeat count.** Only `Unproto` has it, and `Unproto` without a value starts sending. `SHow A` doesn't show it. So the driver changes it but can't know the old value, and leaves it as it is on exit.
- `LICENSE`, which shows the license key. `Version #` says whether there is a license.
- `TR`, which only answers in AMTOR and RTTY.
- The Packet, fax, audio and transceiver menus, which the driver doesn't touch.

Hostmode's own commands that matter for Pactor:

| Command | What it does | Read on the modem |
|---|---|---|
| `I` | Callsign, one for each channel | `N0CALL` on the Pactor channel, `*SCSPT` on the others |
| `%L` | Listen on or off | `1` |
| `%T` | Bytes sent and confirmed. Resets when the link ends | `0`, on the Pactor channel only |
| `L` | Link state, and what is still waiting to be sent | `0 0 0 0 0 0` |
| `%V`, `V` | Firmware and BIOS, short and long | `4.0   2.08 T` |
| `@B` | Free buffer | `968` |
| `%M` | Hostmode extension: 1 also returns text once it has been sent | `0` |
| `%E` | LED brightness | `3` |
| `C`, `D` | Connect, disconnect. `C` during a call shows who is being called | Action |
| `%O`, `%Q`, `%I`, `%C` | Changeover, changeover only while sending, break-in, clear the buffer | Action |
| `G` | Poll for news. Channel 255 lists the channels with news, 254 is the status. With `STATUS` 2, 255 also lists 254 after a change, but nothing is ever sent unasked (tried on 2026-12-28 with 8 s of silence after each change). At the `cmd:` prompt it is. `#STATUS 2` works from Hostmode too, and a change is then listed within 0.02 s (PTC-IIe) | Used all the time. The driver sets `STATUS` 2, and reads 254 when it is listed and once a second |
| `JHOST0` | Leave Hostmode | Action |

The rest are for Packet (`F`, `N`, `O`, `P`, `T`, `U`, `W`, `Y`, `@D`, `@T2`, `@T3`, `%B`, `%F`, `%P`), the Packet monitor (`M`), time stamps (`K`, which gave no value), GPS (`PS`), fax (`@F`, `@S`), KISS (`@K`) and outside scanners (`%W`). The driver leaves them alone.

What the driver has to watch for:

- A channel the modem doesn't have gets no answer, and a repeat brings the previous answer again. So every reply's channel is checked.
- `#` commands never report a mistake, so whether one worked has to be seen from the status.
- A terminal command must never go out without its `#`. Hostmode goes by the first letters, so `PSKA` was taken as `PS` (GPS), and `MYLevel` could be taken as `M` and change the monitor setting.
- Text sent to channel 0 is meant for Packet, and would be transmitted. Text only ever goes to the Pactor channel.
- Some commands keep the modem busy for about a second. It needs more patience than the manual's 250 ms.
- **While it calls, the status says standby**, with only the sending bit set (`8F`). The manual doesn't mention it. The first version of the driver took that for the end of the call, and left Hostmode while the modem was still calling.
- **At the prompt during a call, a return gets no answer**, because it is taken as text for the other station. The byte `1E` asks for the status there without being sent, so the driver asks that first and types nothing if the modem is busy.
- A second `C` during a call is ignored. The modem answers with the callsign it is calling.

## 3. The driver, as far as it goes without a cable

- **The link:** CRC-Hostmode framing, checksum, repeats and lost-packet recovery, tested against the manual's own example and deliberately damaged data.
- **Connect:** reach the modem, leave Hostmode if it is in it, read all settings, enter Hostmode, apply ours. Nothing more is sent if an answer doesn't end in `cmd:`.
- **A link or FEC still running** when the driver finds the modem in Hostmode is ended before leaving it. In terminal mode, what the driver types could go to the other station. Tried with a call. A real link needs the cable.
- **Settings → Modem:** COM port, highest Pactor level (I, II or III), PSK and FSK audio level. The levels show what the modem has until you set your own. Yours are then sent at every connect.
- **Restore:** the old values are also written to a file, so they can be put back after a crash. After one, the modem still has our values, so what the file says counts as the old value, not what was just read.
- **FEC sending** and abort, with no one listening.
- **Debug Monitor** for Hostmode traffic, with a box to send a command.
- **A simulated PTC-II** for the test rig, as there is for the PK-232.

**Built 2026-12-23** in `modem.ptc2`. The simulated PTC-II answers at its prompt with the real one's recorded bytes. What it does in a link was guesswork at first, and now follows what two real ones did. Run by itself, with the real program and its windows (36 scenarios, and 10 of them linked with a simulated PK-232 each way round):

```powershell
.\testStations.ps1 -Sim -Modem ptc2
```

What was decided while building it:

- **More settings are changed than planned**, each because it could act without the user: `LOCK` (it silently blocks every other change), `HCR` (hands the link over at an empty line) and `PDUPLEX` (hands it over by itself). All are 0 while connected, and only changed if they weren't.
- **The modem's own connect text** (`CMSG`) is off while connected. The owner decided that. When someone connects, the modem would take the link at once to send it, and PactorRATT wouldn't show it. `#CMSG 0` takes effect on real ones, and a called modem then stays receiving.
- **Another SCS model** answers the same way, but isn't tested. The user is asked before anything is changed.
- **Restoring is checked.** `#` commands never report a mistake, so after leaving Hostmode the driver reads each changed setting again. One that isn't back stays in the file, `config/ptc2-restore.txt`, and the next connect tries again.
- **Callsigns** have 2 to 8 characters. The modem cuts off longer ones, which would call another station, so the driver refuses them.
- **Typed and macro commands** can't leave Hostmode or Pactor, restart the modem or change its serial speed. A main menu command without `#` is refused too, because the modem would take it for something else.

**On one real PTC-II** with no radio and no cable:

```powershell
.\testStations.ps1 -CheckPtc2 COM13 -NoRadio
```

It takes about 4 minutes. Without `-NoRadio` it leaves out FEC and calls, and never transmits. It tries connecting, settings, a crash, FEC in four ways, abort, and calls that nobody answers. All of it passed on 2026-12-23 (firmware 4.0, no license), without one packet sent twice. The first run found two mistakes about calls, which the simulated modem had not shown. They are fixed, and the simulated one now acts like the real one:

| Question | Answer |
|---|---|
| How long does it take? | At 57600 baud 1.8 to 2.2 s to connect, 0.2 to 0.3 s to disconnect, and 4.3 s to connect when it was left in Hostmode. At 9600 baud 4.3 to 6.6 s, 0.3 to 0.7 s, and up to 8.5 s |
| Does it find the speed when the driver is the first thing it hears after being switched on? | Yes, tried at 9600 baud on both modems. It keeps that speed until it is switched off |
| Do `#PSKAMPL` and `#FSKAMPL` take effect in Hostmode? | Yes |
| Is the callsign set with `I` the same as `MYCALL`? | Yes |
| After a crash, does the next connect find and restore the modem's own values? | Yes |
| Are all 63 settings the same afterwards? | Yes |
| Does FEC work, and an abort? | Yes. Tried at P-I 100 x2, P-I 200 x3, P-II 100 short x1 and P-II 800 long x1. An abort takes 0.15 s |
| How does the modem say that nobody answered a call? | `(31) DISCONNECTED fm CALL` after 44 s (MAXErr is 35), and it goes on sending for 2.2 s after that. That is its Morse ID (`CWID`), so it depends on the callsign and `CWSPEED`: 2.2 s for N0AAA at 160, 3.4 s at 100, and nothing with `CWID` 0. The driver reports it once the modem has stopped |
| Is a call ended before Hostmode is left? | Yes, with `#DD`, in 0.13 s |

## 4. Links, Listen and CQ

**Tried 2026-12-23** over the crossover cable, on a PTC-II and a PTC-IIe, both with firmware 4.1r and no license. Links, chat, changeover, seize, every way to disconnect, abort, Listen, FEC and CQ worked in the first full run. What it showed:

- **Calls heard while listening can't be shown.** At its prompt, the modem prints `[CONNECT FRAME:  CALL]` (the manual spells it differently) 1.2 s after someone starts calling. In Hostmode it says nothing. Tried with each of the two modems listening, one new call for each setting, and every channel from 0 to 31 asked: `PTCHN` 31, 4 and 1, `%L 1` and `5`, `#LISTEN 5`, the Packet monitor on, `%M 1`, every `#STATUS`, `#TERM` 0, 4 and 5, `JHOST5`, and `JHOST1`. Before and after, the same modem did show a call at its prompt. The manual describes the message only for the `Listen` command there (6.50), and its Hostmode chapter never mentions it. So the **Connect** list is hidden for this modem.
- **The delays can make a normal call impossible.** One modem had `TXDELAY` 31 and `CSDELAY` 30 (155 and 150 ms). It switched to sending before the other's answer had ended, so only a long path call got through. The factory values, 4 and 5, work. The driver doesn't touch either.
- **What the modem says:** `(31) CONNECTED to CALL` at both ends, `(31) DISCONNECTED fm CALL` for every end, a timeout included. A link starts at Pactor-I and is at Pactor-II about a second later.
- **It goes on sending for 1 to 2 s after it says that a link is over.** A call or FEC started in that time waits for it.
- **After an abort**, the other station notices after about 40 s.
- **With `LISTEN` on, what the modem hears gets into its answers at the prompt.** Seen on 2026-12-30, with one of the two sending FEC and calling: `TONES` was read as 12 and `PHASE` as 599, from the other's `UR RST: 599 599 QTH: 12`, and a call heard right behind an answer made a connect fail. A wrong value would have gone into the backup, and back onto the modem. So Listen is switched off before anything else is read, and gets its own value back last. Before: 510 questions with it off, none wrong. After: 108 connects while the other modem was sending, 51 on the PTC-II and 57 on the PTC-IIe, and every one of the 62 settings was right each time.
- **A PTC-IIe that another program left in Packet** answers with `pac: ` instead of `cmd: `, and hears no Pactor calls. `QUIT` brings it back, and it hears calls again at once. In Hostmode it still answers `%T` on its Pactor channel then, but comes out of Hostmode at `pac: `. The driver types `QUIT` by itself since 2026-12-30.
- **Status reports can come by themselves** at the prompt (`1E` and a byte), in the middle of anything. The driver filters them out.
- **The PTC-IIe** needs nothing special, so it is used without a question.
- **9600 baud**, the default, is enough: all 35 scenarios passed at that speed too, the same as the recordings made at 57600, and no packet was sent again.
- **After a power cut** in the middle of a session, the driver says after 8 s that the modem stopped answering. The next connect puts the modem's own settings back. This happened by accident during the 9600 run.

What each button sends, all confirmed on the modems:

| Button | Sent |
|---|---|
| Call, long path | `C CALL`, `C !CALL` |
| Cancel, Abort | `#DD`, repeated until the status shows that it is over |
| Send | Text, up to 256 characters a packet |
| Change over when sent, Canned changeover | The text if any, then `%Q` |
| Change over now! | `%C`, `%Q` |
| Disconnect when sent, Canned disconnect | The text if any, then `D` |
| Disconnect now, Disconnect anyway | `%I` while IRS, `%C`, `D` |
| Seize link | `%I` |
| Listen on, off | `%L 1`, `%L 0` |
| Send FEC, CQ | `#U *count`, `#U mode`, the text, `#D` |

- ISS or IRS, activity, level and speed come from the status channel.
- While it listens and hears nothing, the status is `E7`: mode listen, with 7 as the activity, for which nothing is defined. The chip shows LISTENING then. The other SCS modems have the same, each in its own driver.
- **XMIT Inhibit** is hidden. The PTC-II has no such command.
- Control characters are plain text in Hostmode, so a pasted CTRL-D can't disconnect. `//` at the start of a line is different: see Remote commands.

*Proof:* the scenarios that apply, recorded on two PTC-IIs, repeated, and run again with the ports swapped. Then Pactor-I between a PTC-II and a PK-232.

*Done 2026-12-23:* all 35, twice with the PTC-II as station A and once with the PTC-IIe. The two runs match in every recording. They are in `src/test/resources/ptc2-baseline` and `ptc2-baseline-swapped`, with the owner's callsign and connect texts taken out. Recorded again on 2026-12-30, after connecting had changed. Still open: a real link with a PK-232. The simulated ones link.

### When both stations change over at once

Found on 2026-12-30 with a random mix of everything, on both PTCs, and in all seven SCS drivers. A `%Q` waits in the modem's buffer until all text before it is confirmed, which takes up to 3 s on a cable even without text. Two things can go wrong in that time:

| What happened | What it looked like | What the driver does now |
|---|---|---|
| The other station took the link (`%I`) before the `%Q` had its turn. The `%Q` stayed in the buffer | At its next turn the station handed the link straight back, without anyone asking for it. 6 of 7 times | It takes the `%Q` out with `%C`, but only when nothing else is left |
| The other station's modem had such a `%Q` left, and handed the link back at once | The status never showed that the link had gone, so the changeover buttons stayed locked until the link ended | After 10 quiet seconds it hands over again, twice at most. After that the buttons come back |

How it knows that nothing else is left: the third number of `L` counts what waits in the buffer, so a lone `%Q` is 1. Text that is on its way isn't in that number, so `%T`, the characters confirmed in this link, has to match what was sent as well. The callsign of a station that called counts in `%T`, two more than its length. When the numbers don't fit, nothing is thrown away: the rest of the text goes out at the next turn, and the changeover after it. With `CMSG`, `BOX` or `REMOTE` on, the modem sends text of its own, so then nothing is taken out either.

**The count has to wait for the last text.** When a turn with text left begins, the buffer can be empty while the status still shows the other station as sending, and the rest of the text is only on its way. Until 2027-01-01 the drivers took that as "all confirmed" and noted a `%T` that was too low. If a later text was then cut off with exactly as many characters missing, they would have thrown its end away with `%C`. On real modems the wrong count came up 12 times in one night, and no text was lost. Now, once text has stayed in the modem, the count is left alone until this station is shown as sending again.

The other station can have any program, or none, so the second one can happen with any PTC at the other end.

## 5. Finish

Both manuals, the design note with a PTC-II control map, and the build check. Then a version number and a try by hand.

## Remote commands

The PTC-II can let a linked station run commands on it, such as reading its mailbox. Two switches decide it (manual 6.15 and 6.82):

| Setting | What it does |
|---|---|
| `Box` 0 or 2 | Commands need `//` at the start of a line |
| `Box` 1 or 3 | Commands work without `//`, **even with `REMote 0`** |
| `REMote` 0 | Blocks the `//` commands |

So blocking them takes both `Box 0` and `REMote 0`. The owner agreed to block them: the driver sets both while connected, and puts the old values back on exit. Tried over a real link: with both at 0, `//VERSION` from the other station arrives as plain text and nothing happens. With `REMote 1` the modem answers it.

## Sources

- `SCS PTC-II/SCS_Manual_PTC-II_4.0.pdf`: chapter 10 for Hostmode, chapter 6 for the commands. It is SCS's copyright, so git leaves it out. Put your own copy there.
- SCS's PTC-IIpro 4.0 manual: Unproto modes 30 to 41.
- [WA8DED Host Mode User's Guide](https://www.ir3ip.net/iw3fqg/doc/wa8ded.htm) (KB5MU, DB2OS, 1993): the original Hostmode, found by the owner. It is for Packet TNCs, so it has nothing about Pactor or `#`.
- The markdown notes in the `PactorRATT_Alpha-SCS` repo. They show other programs sending `#FSKA`, `#PSKA`, `#MYCALL` and `#DD` from CRC-Hostmode. None is shown sending `#U`.

# SCS P4dragon (DR-7000, DR-7400, DR-7800)

For whoever fixes this driver with a volunteer's log in hand. Nobody has tried it on a real P4dragon yet.

## What it is

One driver for all three models, package `modem.dragon`, ID `dragon`, files and logs in `config\modems\P4dragon`. It began as a copy of the PTC-IIe's driver, which is proven on a real modem.

It uses CRC-Hostmode over the COM port that SCS's USB driver makes, at 829440 baud. The modem works in its PTC-II compatibility mode (`PTCCOMP` 1 or 2), which is on in a new one.

**Source:** SCS's own manual for the DR-7800, <https://github.com/scsptc/Manual_DR-7800>, mostly `Commands.md` and `Hostmode.md`. SCS calls it work in progress, and parts of it still describe the PTC-IIpro. Below, a name in brackets is a heading in it. What it leaves open comes from what a real PTC-II and PTC-IIe do ([PTC-II_Plan.md](../PTC-II_Plan.md)), and from [a discussion about ptc-go](https://github.com/harenber/ptc-go/issues/3), which has a DR-7800's list of commands and some of a DR-7400's answers.

### What is sent

Only what differs from the [PTC-II's control map](../Modem_Driver_API.md#ptc-ii-control-map):

| Action | Sent |
|---|---|
| Connect | At the prompt: return, `LISTEN`, then `LISTEN 0` if it is on, `LOCK`, then `LOCK 0` if the modem is locked, `VERSION ##`, `VERSION #`, 65 settings read. Then each setting that isn't as wanted, and read back. Return, `PMONITOR STOP`, `JHOST4`. In Hostmode: `%T` on the channel that `PTCHN` gives, and `I`. `I CALL` only if the callsign isn't right |
| Highest level Pactor-III | `PTCCOMP 0`, `MYLEVEL 3`, `PTCCOMP` as it was, each read back |
| Disconnect | `#DD` if it is sending, `%L 0` if it is listening, `JHOST0`. At the prompt: the settings the driver or the user changed are read, and those that aren't the modem's own are set and read back. `PTCCOMP` goes nearly last, then `LISTEN`, and only `LOCK` after that |
| Cancel a call, Abort, a call or FEC that failed | `#DD`. If the modem is still sending after 2.5 s, `D` twice, and so on in turn |
| FEC in Pactor-4 | `#U *times`, `#U 405` to `#U 420`, the text, `#D` |
| Restore a backup | At the prompt, each setting and read back, then `SAP` |

## What is different from the PTC-IIe's driver

| Difference | Why |
|---|---|
| Speed 829440 baud. Messages about a silent port speak of USB | The manual doesn't mention the speed. Programs that support the modem use it. Only a COM port is supported. Bluetooth may work through the PC's COM port for it, and Ethernet doesn't |
| Asks `VERSION ##` first. A modem that has `PTCCOMP` is a P4dragon, whatever `VERSION #` says | `VERSION ##` always gives the modem's own letter, H, I or K. `VERSION #` says PTC-II in compatibility mode 2 (Version, PTCComp) |
| Turns `PTCCOMP` on if it is 0, leaves 1 and 2 | The user's decision |
| Turns that mode off for a moment to look at a level of 3, or to set it | In a compatibility mode the modem takes `MYLEVEL 3` for 4 (PTCComp). If it ends up at another level than the user chose, a message says so |
| Everything is set at the prompt, nothing in Hostmode | The manual doesn't mention `#` commands. At the prompt the modem shows whether it took a setting |
| Reads `CONINTEGRITY`, `ANOTCH` and `PTCCOMP` too, and `NUL` instead of `NULL` | They matter for Pactor (CONIntegrity, ANotch). The DR-7800's list has `NUL` without the second L |
| A setting the modem doesn't show is left out, and the log names it | The manual says the commands it leaves out have no function. A DR-7800 still listed all of them in 2020 |
| The editor has fewer settings | Only those in the P4dragon's manual. `HCR`, `BOX`, `REMOTE`, `LOCK`, `TNC`, `SERBAUD`, `CYCLE`, `MAXUP`, `MAXDOWN`, `MAXTRY`, `MAXSUM`, `APOWER`, `AQRG`, `PHASE`, `RLE`, `UMLAUTS`, `CWSPEED`, `CWWEIGHT`, `CHOBELL`, `BELL` and `CWMONI` are gone. The text about `CWid` still names `CWSpeed`, but that text came from the PTC-IIpro. They are still in the backups |
| Audio levels 10 to 9000 mV, `CWID` 0 to 5 with 0 or 4, `EQUALIZE` moderate and strong | PSKAmpl, FSKAmpl, CWid, EQualize |
| Links up to Pactor-4, and FEC in Pactor-III and 4 without a look at the license | The PTC-IIpro's manual lists Pactor-III under LICENSE. The P4dragon's has the same text without that list. The log says when there is no license |
| Pactor-4 FEC offers speed levels 5 to 10 short and 1 to 10 long | Modes 401 to 404 carry no text (Unproto) |
| `SAP` after restoring a backup | The modem forgets its settings when it is switched off, except what was saved (SAP). It then keeps everything it has at that moment |
| `PMONITOR STOP` before Hostmode | While its PACTOR monitor runs, the modem takes no calls and makes none (PMON STop). The driver can't tell whether it ran, so it isn't started again |
| Refuses `#OFF`, `#SAP`, `#LAP`, `#KISS`, `#BT`, `#PMON`, `#BAKUP`, `#HAYON`, `#AT` and `@F1` too | They switch the modem off, keep PactorRATT's settings for good, or take it away from Pactor |
| Nothing is switched for Packet | The manual has no `PR` or `PT` in Hostmode, and other programs don't need one either |

A change in the settings editor counts from the next connect. `Parameters.SHOWN_IN_HOSTMODE` turns that around once a log has shown that `#` commands work.

## Not certain until a real one is tried

The log is `config\modems\P4dragon\log-….txt`. `TX` and `RX` lines are bytes, `--` lines are the driver's notes.

| Assumed | If it is wrong | What shows it in the log |
|---|---|---|
| The prompt is `cmd: `, and a status request (`1E`) is answered, as on a PTC-II | Connecting fails with "not with the P4dragon's prompt" | `RX` after the first `TX 1E` and `TX 0D` |
| `VERSION ##` answers like `VERSION #`, with the letter after `#0:` | `VERSION #` and `PTCCOMP` decide. With neither, the user is asked | `VERSION ##: …` |
| `PTCCOMP` without a value shows a 0, 1 or 2 on its first line | It is left alone. A highest level of Pactor-III ends as Pactor-4, with a message | `PTCCOMP: …`, or its name in "This modem doesn't show these" |
| `MYLEVEL` shows its number after the first colon, also a 4 | The level is left alone | `MYLEVEL: …` |
| A 3 stays a 3 when the compatibility mode is on again | A message names the real level | `Highest Pactor level: 3 in native mode, then shown as 4` |
| **`#` commands work in Hostmode.** The manual doesn't mention them. Other programs send `#DD`, `#PSKA` and `#FSKA` to a P4dragon, none is known to send `#U` | FEC doesn't start, with a message after 4 s. Abort falls back to `D` twice | After a typed `#TXDELAY 9`: "After Hostmode, TXDELAY is 9, and was … before" |
| `#D` ends FEC after the text | The modem sends idle until its own end after 4 minutes, or until Abort | The status stays `Cx` after the text |
| While calling, the status is `8F` (standby with the sending bit) or says Pactor ARQ | The program says after 6 s that the call failed, though the modem goes on calling. If the station answers, the link still shows. ptc-go asks `L` instead: its sixth number is 1 during a call, 4 in a link | `NEWS callFailed(the modem is in standby)`, and `RX … FE 07 03 …` during the call |
| While it listens and hears nothing, the status is `E7`, as on a real PTC-II and PTC-IIe | The chip in the FEC window says STANDBY, not LISTENING | The status with Listen on and a quiet channel |
| Links are announced as `CONNECTED to CALL` and `DISCONNECTED fm CALL`, code 3 on the Pactor channel | No window opens for a link. An end is noticed from the status after 2 s | `Link news: …`, or `Code n: …` |
| The speed byte in Pactor-4 counts from 0. The manual says 0 to 10, but has 10 speed levels | The shown speed level is one too high | The third status byte. A `0A` in Pactor-4, or never a `00`, means it counts from 1 |
| The level byte is 4 in Pactor-4 also in compatibility mode | Pactor-III is shown | The second status byte |
| A license isn't needed for Pactor-III and 4 | Such links may use up trial links | "The modem doesn't say that it has a permanent license", and `#5:` in the version |
| `I` gives the callsign Pactor uses, the same as `MYCALL` | It is set again there. The main window shows what the modem says | "In Hostmode the callsign is …" |
| `JHOST0` is answered, or at least obeyed | Tried three times, and the prompt decides. If it stays in Hostmode, the next connect puts the settings back | "The P4dragon didn't come back to its prompt" |
| Newer firmware may send a line of its own log (channel 248) instead of the list of channels. From another program's author, not the manual | Taken as no news, and written to the log | "The modem's own log: …" |
| A new modem takes its placeholder `*SCSPTC*` back as callsign | It keeps the user's until it is switched off | "The modem had no callsign of its own" |
| `SAP` keeps the settings | A restored backup is lost when the modem is switched off | `SAP: …` |
| Others calling aren't reported in Hostmode, as on a PTC-II | They would show as received text | `[CONNECT-FRAME` in the text |
| The CW speed has no function | It can't be set in the editor | The user hears it |
| With `STATUS` 2, channel 255 lists channel 254 after each change of the status (Auto status in Hostmode), as on a PTC-II and PTC-IIe | It is asked every time, as without it. Nothing else changes | No `The modem says when its status changes` |
| `L` and `%T` count what waits in the modem and what is confirmed, as on a real PTC-II and PTC-IIe | After CHO and Seize at the same moment, the link can come straight back once more. Text is never thrown away, because the numbers have to fit first | `The other station took the link before it was handed over`, and who had the link after the next changeover |

## A first test for a volunteer

No radio for steps 1 to 7: unplug it, or switch it off. After the last step, send the newest log.

1. Under **Settings → Modem…**, pick **SCS P4dragon** and its COM port. Leave the speed at 829440.
2. **Modem → Connect**. The main window should show your callsign as the modem has it.
3. In **Modem → Dev Tools → Debug Monitor…**, send the command `#TXDELAY 9`.
4. **Modem → Disconnect**. The log now shows whether the command worked, and the modem gets its own value back.
5. **Modem → Connect** again.
6. Send a short text with FEC, Normal. Watch whether the modem sends it and then stops.
7. Send a long text with FEC, and press **Abort** while it goes out. The modem should stop at once.
8. With the radio on, call a station you have arranged this with.
9. Send text both ways, with a changeover each way. Note the speed the window shows and the one on the modem's display.
10. End the link with **Disconnect when sent**.

If all that works, one more: set **Highest Pactor level** to Pactor-III under **Settings → Modem…** and connect. A message comes only if the modem didn't take it.

# The PK-232's Pactor settings, by firmware

Which settings matter for Pactor, and which firmware has them. Read on 2026-12-24 from the command tables and the code in the firmware itself, and compared with the manual. The PK-232's and PK-900's drivers are built on this. The images are in `firmware/`, only on the owner's computer.

**Not tried on a real TNC yet:** changing these in Host Mode and putting them back. The plan for that is [Test_Plan_PK232_Settings.md](Test_Plan_PK232_Settings.md).

## What each firmware added for Pactor

| Firmware | Date bytes | What is new for Pactor |
|---|---|---|
| 7.0 | 93 03 05 | Pactor itself: `PACTOR` `PTCONN` `PTLIST` `PTSEND` `OVER`, and the settings `MYPTCALL` `PT200` `PTHUFF` `PTOVER` |
| 7.0, "05.MAR.93 N" | 93 03 05, the same | **Nothing. This one has no Pactor at all** |
| 7.0a | 93 12 01 | `PTROUND` and `ARXTOR`. (Also `ATXRTTY` `EXPERT` `GUSERS` `HOSTKEY` `MOPTT` `MYGATE`, which have nothing to do with Pactor) |
| 7.1 | 95 09 13 | Nothing. Its 12 new commands are for GPS |
| 7.2 | 98 08 10 | Nothing. It has the same commands as 7.1 |

`UCMD`, `ADELAY` and the rest of the list below are in all of them.

**The "N" firmware.** The two builds of 5 March 1993 differ in exactly the Pactor commands: the N one has none. So N most likely means "no Pactor", but no manual says it. The date can't tell them apart. The driver asks for `PT200` before anything else, and says so when the TNC doesn't know it.

**The Pactor serial number.** Two units with the same firmware have the same low chip, and high chips that differ in six bytes at `$400A`. The firmware also has the message `DISCONNECTED: S/N Timeout`. That fits the owner's idea of a license number in each unit. What the number does isn't known.

## Settings the user can change

| Setting | Host | What it can be | Factory | The Pactor code reads it |
|---|---|---|---|---|
| `ADELAY` | `AD` | 1 to 9 | 4 | Yes |
| `AUDELAY` | `AQ` | 0 to 120 | 2 | Not seen there. The PK-900's manual names Pactor |
| `ARQTMO` | `AO` | 0 to 250 | 60 | Yes |
| `PT200` | `PB` | on, off | on | Yes |
| `UCMD 0` | `UC0` | 0 to 30 | 3 | Yes |
| `UCMD 1` | `UC1` | 0 to 30 | 6 | Yes |
| `UCMD 2` | `UC2` | 0 to 9 | 2 | Yes |
| `UCMD 3` | `UC3` | 0 to 60 | 5 | Yes |
| `PTHUFF` | `PH` | 0 or 1. 2 and 3 are reserved, and refused since 2026-12-29 | 0 | Yes |
| `RXREV` | `RX` | on, off | off | Yes |
| `TXREV` | `TX` | on, off | off | Not seen there. It works on every sent tone |
| `ACRRTTY` | `AT` | 0 to 255 | 71 | Yes |
| `ALFDISP` | `AI` | on, off | on | Yes |
| `ERRCHAR` | `ER` | `$00` to `$7F` | `$5F` | Yes |
| `UBIT 9` | `UB9` | on, off | on | Yes |
| `AAB` | `AU` | up to 24 characters | empty | It is the answer `UBIT 9` turns on |
| `PTROUND` | `Pr` | on, off | off | Yes. From 7.0a |

**The manual names only AMTOR or RTTY for several of these,** such as `ADELAY` and `ACRRTTY`. The Pactor code reads them all the same, so they count in Pactor too. The editor quotes the manual and adds a note.

**`UBIT 17` (`UB17`) and `SQUELCH` (`SQ`) are locked since 2026-12-29.** The Pactor code reads both, but with `UBIT 17` on, two real PK-232s didn't wait for a clear channel. Why, and why the settings below are locked: [Settings_Locks_Plan.md](Settings_Locks_Plan.md).

**Different from the factory by default:** a new `init.ini` has `PTHUFF = 1`, so compression is on. It also has `PT200 = ON`, which is the factory value.

- The manual says that compression only works with 7-bit characters. The program sends nothing else to these TNCs: an é goes out as `?`.
- The PD bug check turns compression off while it runs, because it goes by how long a text takes. The times it knows are from without compression.

## Settings PactorRATT sets itself

`MYCALL` and `MYPTCALL` from the user's [two callsigns](#the-two-callsigns), and `ACRDISP` from the wrap columns. `HPOLL` `EAS` `WORDOUT` `TRACE` `WIDESHFT` `ARXTOR` `UBIT 17` `SQUELCH` off. `UBIT 10` and `UBIT 11` on. The characters it sends as commands to their factory values: `RECEIVE` `$04`, `PTOVER` `$1A`, `CWID` `$06`, `HEREIS` `$02`, `TIME` `$14`, `CANLINE` `$18`.

Only what isn't like this already is sent. All of it but the two callsigns is put back at disconnect. An empty `MYPTCALL` reads as `none`, in small letters, and only a space empties it: `Mf` and a space. `Mfnone`, `MfNONE` and `Mf%` make a callsign of the word or sign. Seen on a real 7.0a and 7.2 on 2026-12-28. Test builds up to on-air-test3 left `NONE` as the callsign, so the driver takes that for none too.

### The two callsigns

`MYCALL` is for packet and the Morse ID. For Pactor all four firmware versions use `MYPTCALL`, and only when that is empty do they copy the 6 characters of `MYCALL` into it, without the SSID.

| | `MYCALL` | `MYPTCALL` |
|---|---|---|
| **Settings → Program** | Callsign, `packetCallsign` in `settings.json` | Pactor Callsign, `callsign`. Versions up to 0.0.122 only read this one, and send it in Pactor |
| Characters | 6 letters and digits with at least one letter, and an SSID from 0 to 15. One of 0 isn't shown | 8. The manuals of the PK-232 and PK-900 give no number, the DSP-2232's says 8, and the PK-232's firmware sends 8 at most. A real 7.0a and 7.2 take 8 and refuse 9 (status 04) |
| Punctuation | Only the dash of the SSID | Any, as in `K6RFK/ZL` |
| A callsign for each radio port, `N7ML/N7ML-1` | On a PK-900. A single one is for port 1, and port 2 keeps its own | No |
| New from the factory | `PK232`, or `PK900/PK900` | By the manuals `PK232` or `PK900`. Real PK-232s have none |

**Since 2026-12-30** the program has a setting for each, and the drivers of the PK-232 and PK-900 set both at connect (`TncInitializer.setCallsigns`, with the limits in `Calls`):

- **Both stay in the TNC** after disconnect, because nothing PactorRATT does uses `MYCALL`. It only matters to what uses the TNC afterwards. The backup of the first connect still has the callsigns from before.
- Callsign can be empty. Then `MYCALL` is left alone. Pactor Callsign can't.
- While Pactor Callsign is empty, it is filled in from Callsign as the user types: `AA6DW/AA6DW` becomes `AA6DW`, and `KJ7RBS-7` becomes `KJ7RBS` (`Callsign.bare`). After that it only changes when the user changes it.
- What the modem can't take is refused in Program settings, at connect, and with a message when another modem is picked (`ModemType.callsignProblem` and `pactorCallsignProblem`). Nothing is cut off or trimmed at connect any more.
- Everything else in the program goes by Pactor Callsign. Logs, on-air reports and the lists of heard stations use it without `/P` and the like.
- `MYCALL` can't be the same as `MYMAIL`, and on a PK-900 as `MYGATE`. If the TNC refuses it, a message says so and the connect goes on. If it refuses `MYPTCALL`, the message says not to transmit.
- A station with more than 8 characters isn't called: `PTCONN` takes 1 to 8.
- A `settings.json` from before has one callsign for both. It becomes Pactor Callsign without SSIDs or the same call again, and stays in Callsign if `MYCALL` takes it (`ConfigStore.splitCallsign`).

From 2026-12-28 to then only `MYPTCALL` was set, and before that both were set to the same.

## How Host Mode shows them

| Kind | Answer |
|---|---|
| Switch | `Y` or `N` |
| Number | As at the `cmd:` prompt |
| Character | `$1A` |
| `UBIT`, `UCMD` | Without the number: `UB10` is answered with `UBY`, `UC0` with `UC3` |
| Text | As it is. `%` empties one |
| An empty text | Only the two letters |
| A command the firmware doesn't have | Status `$07` |
| A value that isn't allowed | Status `$05` |

One question took about 180 ms on a real PK-232, so reading all 36 should take about 7 seconds. That happens at every connect, as the owner decided. A quicker start is only for when users complain.

## How the tables are stored

For whoever reads another image. `firmware/tools/settings.py` does this.

- Each entry has six bytes, then the name. The bytes are: type, lowest, highest, flags, and the address in RAM (low byte first).
- The first letter of the stored name isn't part of it. `HPTHuff` is `PTHuff`, and its Host letters are the second one and then that first one: `PH`.
- The last letter has bit 7 set.
- A type with bit 7 set has its limits packed into one byte. `ADELAY`'s `$19` means 1 to 9, not 25.
- The Pactor code is in the high chip, in the bank that starts at `$4000`.

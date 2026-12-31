# Alpha TNC Init Sequence

Ordered steps used by `TncInitializer` after **Modem → Connect**. COM framing is whatever the user set under Settings → Modem (default 9600 8N1).

## 1. Open serial

Open the configured port with baud / data bits / parity / stop / flow from `AppConfig`.

## 2. Autobaud kick

When AUTOBAUD is ON (Host `Ab`), the TNC runs autobaud on power-on and on every RESTART. One asterisk (`*`, `0x2A`, no CR) sets terminal speed TBAUD; the routine detects 110–9600 baud at 7E1 or 8N1.

1. Drain inbound
2. Send `*` (no CR)
3. Monitor serial RX until **500 ms of clear air** (no received bytes), capped at 15 s total wait
4. Capture startup/sign-on text from RX
5. If non-empty, show a modal popup (**OK** only) before continuing init
6. Reset Host frame parser and drain inbound so Host framing starts clean

## 3. Detect Host Mode

1. Send `OGG` probe: `01 4F 47 47 17`
2. Success: `01 4F 47 47 00 17` → already in Host Mode
3. Else try double-SOH resync: `01 01 4F 47 47 17`
4. Else assume command mode and enter Host (step 4)

## 4. Enter Host Mode (if needed)

ASCII command-mode lines (CR-terminated), with short settle delays:

1. `AWLEN 8`
2. `PARITY 0`
3. `8BITCONV ON`
4. `RESTART` (longer settle)
5. Autobaud kick again (`*`, quiet-air capture + optional startup popup) — RESTART re-enters autobaud when AUTOBAUD is ON
6. `HOST ON`
7. Re-probe `OGG` (then resync once)

Failure → close port; stay offline.

## 5. Compatibility gate

1. Host `AE6` (decimal address for `$0006`) then four `MM` reads → bytes `$0006..$0009`
   - `AE` ack: payload `AE` + binary status `0x00` (OK)
   - `MM` response: payload `MM` + `$` + ASCII hex digits (e.g. `MM$93` → byte `0x93`), not binary status + data
2. Apply policy from [`Compat_Memory_Map.md`](Compat_Memory_Map.md):
   - Show a non-blocking **TNC Firmware / Hardware** popup with decoded firmware date (`$0006..$0008`) and all hardware bits of `$0009` (**OK** or auto-close after 4 s); init continues without waiting
   - Listed pre-v7 fingerprints → **hard refuse** (close; no `tncConnected`)
   - Supported v7.x → continue
   - HK / UDC / unknown → **warn** dialog (`KJ7RBS@gmail.com`) + Continue/Cancel

## 6. Coded Alpha init

Case-sensitive Host mnemonics.

**Host Mode encoding** (hardware-verified):

- **No space** between the 2-letter mnemonic and its argument (`HPN`, not `HP N`).
- ON/OFF boolean switches: `Y`/`N` (`HPN` = HPOLL off). Verbose `ON`/`OFF` also work without space (`HPOFF`) but `Y`/`N` is preferred.
- **Two-argument commands** keep a space *between* arguments (Ch. 4 §4.2). UBIT 10: query `UB10`; set `UB10 Y` / `UB10 N`. Do not glue `UB10Y`.
- Some parameters take **integers**, not `Y`/`N` — e.g. PTHUFF Host `PH` uses a decimal level (`PH0` = off), not `PHN`.
- `ADDRESS` (`AE`) takes decimal digits after the mnemonic (`AE6` for `$0006`).
- `MEMORY` read response is `MM$hh` (ASCII hex after `$`); see step 5.
- **Command pacing (Ch. 4 §4.3):** The PK-232 always issues a response to each command; wait for that response before issuing another command.

**What happens, in order.** Since 2026-12-24. Before, the same fixed list was sent at every connect, and stayed on the TNC.

1. **Read** all 36 settings that matter ([PK232_Pactor_Settings.md](PK232_Pactor_Settings.md)). A TNC that doesn't know `PT200` has no Pactor, and is refused with a message. Any other setting it doesn't know is left out from here on.
2. **Back up** what was read to `config/modems/PK-232/settings-backup.1`. The older ones move down, and five are kept.
3. If the last session ended without a disconnect, the settings it left changed go back first. Then `ML<call>` and `Mf<call>` set the user's two callsigns, if the TNC doesn't have them yet. They stay after disconnect ([why](PK232_Pactor_Settings.md#the-two-callsigns)).
4. **Write down** in `settings-backup-restore` what is about to change, then set only what isn't right already, and read each one back. That is what the program needs (table below), then `[INIT]` from `config/modems/PK-232/init.ini`.
5. `Pt`, Pactor standby.
6. `XOY`, only if **Switch XMIT Inhibit off** is checked in Settings → Modem (default off).
7. The user's own Host commands under `[COMMANDS]` in `init.ini`.

| The program needs | Because |
|---|---|
| `HPN` | HPOLL off: the TNC reports by itself |
| `EAN` | EAS off |
| `WON` | WORDOUT off |
| `TRN`, `WIN`, `ArN` | TRACE, WIDESHFT and ARXTOR off |
| `UB10 Y`, `UB11 Y` | It reports each change of status, and a new link |
| `AA<n>` | **Wrap lines after** from Settings → Modem (decimal) |
| `RE$04` `PV$1A` `CW$06` `HR$02` `TM$14` `CL$18` | The characters the program sends as commands, at their factory values |

A new `init.ini` has `PT200 = ON` and `PTHUFF = 1`: 200 baud and compression are both on, as the owner decided on 2026-12-24. Every build before that turned compression off.

**`[INIT]`** has settings by the manual's names, such as `ADELAY = 4`. The editor under Settings → Modem writes them. One that can't be used is named in a message, and the connect goes on.

**`[COMMANDS]`** has Host commands as in the old `config.ini`, whose lines are copied there once. `OP` / `MM` / `AE` are skipped with a warning. Extra spaces are collapsed with a warning. A bad ACK aborts Connect.

**At disconnect,** exit, or a cancelled connect, every changed setting but the two callsigns gets the TNC's own value again, `HPOLL` last. Then `settings-backup-restore` is deleted.

## 7. Success

Set `tncConnected = true`. Main-window **Connect** remains ARQ-only; use **Modem → Disconnect** to close the session.

## UI entry points

| Action | Meaning |
|---|---|
| **Modem → Connect** | This init sequence |
| **Modem → Disconnect** | Close Host session / abort in-flight connect |
| **Modem → XMIT Inhibit** | Checkbox, enabled only when connected. Checked sends `XON` (XMITOK OFF, PTT disabled); unchecked sends `XOY`. Not saved: after setup and `[COMMANDS]`, Connect queries `XO` and sets the box from the TNC. Connect sends `XOY` only if **Switch XMIT Inhibit off** is checked. Never sent on disconnect or exit. Status shows `TNC: XMIT inhib` while checked, and Call (ARQ), Send FEC, and CQ are disabled. |
| **Modem → Debug Monitor…** | Live raw serial hex + ASCII; manual **Command** + **Payload** Send (Host CTL `0x4F`, mnemonic + args with no space). If connect fails while this window is open, the serial session stays open for debugging until the monitor is closed (or **Modem → Disconnect**). |
| Main **Connect** button | Start ARQ (`PTConn`) — requires `tncConnected` |

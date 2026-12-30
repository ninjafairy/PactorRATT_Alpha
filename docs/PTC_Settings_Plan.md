# PTC settings: init file, backups and editor

For the SCS PTC-II and PTC-IIe. The PK-232, the PK-900 and the HAL DXP38 have the same idea since 2026-12-24, with their own files and rules: [PK232_Pactor_Settings.md](PK232_Pactor_Settings.md), [PK-900](Drivers/PK-900.md), [DXP38](Drivers/DXP38.md).

**Status:** built, and tested on a real PTC-II and PTC-IIe on 2026-12-23. The manuals are still to do.

**The other SCS modems** (PTC-IIex, PTC-IIpro, PTC-IIusb, PTC-IIIusb, P4dragon) have all of this too, each with its own files. Nobody has tried them on a real one, so by decision 3 a change in their editor only counts from the next connect. What else is different is in [`Drivers`](Drivers).

**Done means:** a user can change any Pactor setting for PactorRATT in a window, the modem gets its own values back at disconnect, and a modem that was reset can be put back from a backup.

## Decided

Answers from the owner, 2026-12-23.

1. The modem's values are saved to a file before the init values are set, and loaded back at shutdown.
2. Settings may be set and checked in terminal mode, before Hostmode. This changes the old rule, which allowed only reading there. Once in Hostmode, nothing leaves it until disconnect.
3. An edit can take effect at once, but only for settings where a test has proven that Hostmode really changes them.
4. The editor has the Pactor settings listed below, and `PSKA` and `FSKA`.
5. Descriptions are quoted word for word from SCS's manual.
6. A backup is made at every connect, without checking anything first.
7. Modems are told apart by hardware type. The PTC-IIe gets its own driver, for now the same as the PTC-II's, and its own folder. A backup is only restored to the same type.
8. A backup has the 63 settings the driver already reads, used by PactorRATT or not. (The version, which isn't a setting, makes it 62.) The other menus and the license key stay out.
9. The PTC-IIe's driver is a full copy, so that a fix for one model can't break the other. A fix that is for both has to be made in both.
10. The audio levels can be set in the editor and still under **Settings → Modem**. It is the same value in both.

## Files

```
config\modems\
    PTC-II\
        init.ini
        settings-backup-restore
        settings-backup.1          newest
        settings-backup.2
        settings-backup.3
        settings-backup.4
        settings-backup.5          oldest, dropped by the next one
    PTC-IIe\
        the same
```

- **`init.ini`** is what PactorRATT uses instead of the modem's own value. The editor writes it, and it can be edited by hand.

  ```ini
  [INIT]
  TXDELAY = 4
  CSDELAY = 5
  ```

- **`settings-backup-restore`** has the modem's own values while something on it is changed. It is deleted once they are back. It replaces `ptc2-restore.txt`; one that is left over from an older build is still used once.
- **`settings-backup.1` to `.5`** are plain text. Each starts with the date, the modem type, firmware, callsign, and the electronic serial number if the modem has one, so that two modems of one type can be told apart by eye.
- The connect text is in the backups. It is never written to the debug log.
- The audio levels are the only ones not in `init.ini`: they stay in `settings.json`, where **Settings → Modem** has them.
- The launcher carries the whole `config` folder over to a new build, so these come along.

## Connecting

1. Read every setting at the prompt.
2. If `settings-backup-restore` is still there, the last session didn't end properly, and the modem still has some of PactorRATT's values. For those, the file says what the modem's own are, so the backup gets the right ones. Then all of them go back at once, before anything is changed again: only one change of each setting can be remembered.
3. Move the backups down one, drop the fifth, and write `settings-backup.1`.
4. Write `settings-backup-restore`.
5. Set what is in `init.ini` and differs. Read each one back.
6. A line the modem refuses, or that didn't take, is named in a message. The connect goes on without it.
7. Enter Hostmode, then the rest as today.

Not accepted in `init.ini`, and named in the same message: commands that aren't settings, such as `RESTART`, and settings PactorRATT controls itself (see the editor).

## Disconnecting

- Every setting that was changed gets its own value back, and is read back at the prompt.
- That is only what PactorRATT knows it changed, which takes under a second. If a macro or the Debug Monitor sent a command, all settings are compared with the file, because PactorRATT can't know what that command changed.

## Editor

A button in **Settings → Modem** opens it.

| Setting | In the modem | For PactorRATT | Factory |
|---|---|---|---|
| Transmit delay (`TXDELAY`) | 31 | 4 | 4 |
| Response delay (`CSDELAY`) | 30 | 5 | 5 |

The values are from the last connect. Before the first one, the window says to connect once.

The two delays, as an example. Clicking a row opens a popup with the manual's text and its section number, the allowed range, a field or list for the new value, and:

- **Enter:** saves to `init.ini`. With a connection, and no call, link or FEC, it also goes to the modem at once if the test proved that this works. Otherwise the popup says that it counts from the next connect.
- **Cancel:** changes nothing.
- **Use the modem's own:** takes it out of `init.ini`.

**Since 2026-12-29** there are free, risky and locked settings, and more of them are shown: [Settings_Locks_Plan.md](Settings_Locks_Plan.md) has them all. Below is how it began.

**Can be changed (28):**

| Group | Settings |
|---|---|
| Audio level | `PSKAMPL`, `FSKAMPL` |
| Timing | `TXDELAY`, `CSDELAY` |
| Link | `CONTYPE`, `MAXERR`, `CYCLE`, `MAXUP`, `MAXDOWN`, `MAXTRY`, `MAXSUM` |
| Signal | `APOWER`, `EQUALIZE`, `TONES`, `MARK`, `SPACE`, `AQRG`, `PHASE` |
| Text | `MODE`, `RLE`, `UMLAUTS` |
| CW ID | `CWID`, `CWSPEED`, `CWWEIGHT` |
| Sound and display | `CHOBELL`, `BELL`, `CWMONI`, `BRIGHTN` |

**Shown in grey, with where to change them:** `MYCALL`, `MYLEVEL`, `LISTEN`.

**Shown in grey, because PactorRATT needs them as they are:** `LOCK`, `BOX`, `REMOTE`, `CMSG`, `HCR`, `PDUPLEX`, `PTCHN`, `STATUS`, `TERM`, `TNC`, `SERBAUD`, `ESCCHR`.

**Manual text:** in `manual.txt` in each driver's resources, from that model's own manual, credited to SCS. It can be replaced without touching code. For `TONES` it also has the PTC-IIpro's text, because 3 to 5 are only in that manual. The PTC-II's firmware 4.1 has them too, and Pactor-III needs one of them. Since 2026-12-28 PactorRATT sets 4 when the user hasn't chosen anything.

## Restoring a backup

A button in the editor. Only without a connection to the modem in Hostmode, because the values have to be set and checked at the prompt.

1. Pick one of the five, by date and modem.
2. The program connects to the prompt, reads all settings, and lists only what differs.
3. Untick what should stay. Then **Restore**.
4. Each value is set and read back. What didn't take is listed.

`NAVTEX` is in the backup only to read. There is no one command that sets it.

**Limits:** a reset also erases the modem's mailbox and log, which aren't in the backup. After a reset, a backup from before it is dropped after five connects, so restore it before then.

## PTC-IIe

- It has its own entry in the modem list, its own ID (`ptc2e`), folder, limits and manual text. Its audio levels go from 30 to 3000 mV, the PTC-II's from 10 to 1000.
- Connecting a PTC-IIe with **SCS PTC-II** picked, or the other way round, stops with a message that names the right one. A PTC-IIe user of `ptc2-test1` has to pick it once, and set the port again.
- Other models are asked about, as before. Their backups go to a folder with their own name, and can't be restored from the editor.

## Parts

1. **Folders, backups, `init.ini` and putting back.** Built.
2. **The editor** with the manual's text. Built.
3. **Restoring a backup.** Built.
4. **The PTC-IIe's driver**, a full copy with its own limits and manual text. Built.
5. **Tests on both modems.** Done 2026-12-23, on a PTC-II and a PTC-IIe with firmware 4.1r. Nothing was transmitted.
   - **Every setting the editor or the driver changes really changes in Hostmode**, all 35 on both modems: each got two other values there, and showed them at the prompt afterwards. So an edit takes effect at once.

     ```powershell
     python src\test\ptc2\ptc2_probe.py changes COM12
     ```
   - **The whole path works:** init file, crash, putting back, and a restore after 58 settings were changed as a reset would, the connect text included. All 63 settings were the same afterwards.

     ```powershell
     .\testStations.ps1 -CheckPtc2 COM12
     ```

     ```powershell
     .\testStations.ps1 -CheckPtc2 COM13 -Modem ptc2e
     ```
   - What only the real ones showed: `PHASE` has a plus above 0 (`+3 PPM`), and with `LFIGNORE` at 1, as it is in a new modem, every line at the prompt also ends with a line feed. Both are handled now, and the simulated modem does the same.
   - **A locked modem** (`LOCK` 1) shows none of its settings, only `*** COMMAND LOCKED!`. The simulated modem showed them, so nobody noticed that the callsign and the init file weren't used on a modem that was locked before the connect, and that its backup was nearly empty. Found and fixed on 2026-12-24, in all SCS drivers: they ask for `LOCK` first, open the modem to read it, and lock it again at the end, also after a crash or a cancelled connect.
   - **Links between the two real modems**, on 2026-12-24 with the drivers of `multimodem-test1` and an audio cable: all 35 scenarios passed with each modem as station A, compared with the recordings. FEC, abort and unanswered calls passed on each modem by itself.
6. **Both manuals**, and a build `ptc2-test2`. To do.

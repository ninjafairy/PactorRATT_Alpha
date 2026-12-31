---
title: PactorRATT Operator Manual
product: PactorRATT_Alpha
version: 0.0.124
version_note: 0.0.124, or dev when the program is not running from a packaged jar
date: December 2026
audience: Licensed amateur operator, day to day
license: GNU Affero General Public License, version 3 (AGPL-3.0)
---

# Before you start

Read this chapter before you connect a radio. PactorRATT is a chat terminal. The modem is what keys the transmitter. Its own manual may call it a TNC. After you pass the startup dialog, the program can connect to the modem and start to listen with no further click, and an incoming link opens a chat window with no extra confirm. Stay at the station.

## The radio can transmit

:::warning The transmitter is the modem's
PactorRATT does not set frequency, power, or duty cycle, and it does not check your license. You choose the frequency, you identify the station, and you decide when the radio may transmit. Do not leave the program running unattended.
:::

The startup dialog says the program may leave the radio in transmit. Treat that as an operating rule. If a call times out, if an abort fails, or if you kill the program from outside, the software may no longer be in a position to tell the modem to stop. Watch the radio until it is back on receive.

Chat text on the screen is memory only. It is written to a file only when you use **Save transcript**. Closing a window, turning on **Close older ARQ windows**, or ending the process does not save the QSO. **Log QSO** sends the details of a contact to a logging program, never the chat text.

## The startup warning

The first window is titled `PactorRATT_Alpha — Warning`. It shows a flashing `!!WARNING!!`, the Java version that is actually running, and a Build line. On a packaged jar that Build line is `0.0.124`. If the program was not started from a packaged jar, the same line reads `dev`.

:::dialog Text of the startup dialog
PactorRATT_Alpha is in active development.
It WILL: Change some settings on your PK-232 while it is connected
It MAY: Leave your radio in transmit, don't use unattended
It probably WON'T: Do anything terrible.

The program should put them back and exit host mode when closed normally. Your callsigns stay. After a crash, it does that at the next connect.
:::

The text names the modem that is picked under **Settings → Modem…**, so with another modem some of it is different. Two buttons sit under the text:

1. **Don't break my stuff** is the default. Pressing it, or **Enter**, exits. Nothing is sent to the modem. No settings file is created.
2. **Risk it for the Biscuit** continues into the main window.

The warning window's close box does nothing. You have to press one of the two buttons.

If the saved **Pactor Callsign** is AA6DW, KI7QI, or KJ7RBS, the dialog adds one personal line. That line does not change the buttons or anything sent to the modem.

:::note What happens to your modem's settings
At each connect the program reads the modem's own settings and keeps a backup of them. It then changes only what it needs, and what you have chosen. The modem gets its own settings back when you disconnect or exit. Only your callsigns stay in a PK-232 or PK-900. After a crash or a power cut, the next connect does that. The HAL DXP38 is the exception: it cannot show its settings, and it forgets changed ones when it is switched off. The details are in Connecting the modem.
:::

A normal exit is **File → Exit** or the main window's close box. That path stops the modem, puts its settings back, and leaves Host Mode. **Modem → Disconnect** does the same and keeps the program open. Ending the process from the operating system does none of it.

## What you are responsible for

| You | The program |
| --- | --- |
| License, band privileges, frequency, power, and station identification | Writes the callsigns you saved. It checks only that the modem can take them |
| Staying at the radio while the modem is connected | Can connect and listen at startup if those options are on |
| Saving a QSO you want to keep | Keeps the transcript on screen until you save it or the window is gone |
| Disconnecting before you walk away | Stops the modem, puts its settings back, and leaves Host Mode on **File → Exit**, the main-window close box, and **Modem → Disconnect** |

One folder runs one copy. A second start from that same folder shows `PactorRATT is already running from this folder.` and exits. A second folder is a separate setup. Nothing in the program stops two folders from being aimed at one COM port; the second open fails.

# What PactorRATT is

PactorRATT_Alpha is a portable Java program for one licensed operator and one modem at a time. It is a Pactor chat terminal in Host Mode. The modem performs the link, the retries, and the on-air framing. The program shows the text, the link state, and the controls.

**Help → About** calls it `Portable Pactor chat (Alpha)`, and lists the modems.

## The modems

**Settings → Modem…** is where you pick yours.

{cols: 34,26,18,22}
| Modem | Connection | Pactor levels | Tried on a real one |
| --- | --- | --- | --- |
| PK-232 | COM port, 9600 baud | I | Yes |
| PK-900 | COM port, 9600 baud. The radio goes on port 1 | I | Not yet |
| SCS PTC-II and PTC-IIe | COM port, 9600 baud | I and II, III with a license | Yes |
| SCS PTC-IIex and PTC-IIpro | COM port, 9600 baud | I and II, III with a license | Not yet |
| SCS PTC-IIusb | USB as a COM port, 115200 baud | I and II, III with a license | Not yet |
| SCS PTC-IIIusb | USB as a COM port, 115200 baud | I to III | Not yet |
| SCS P4dragon | USB as a COM port, 829440 baud | I to 4 | Not yet |
| HAL DXP38 | COM port, 9600 baud, `RTS_CTS` | I | Not yet |

A modem that nobody has tried is marked `(untested)` in the list. Its driver was written from the manual. The first time you connect it in a run of the program, a question titled `Untested modem` says so. Everything that connection sends and receives goes into a log in the modem's folder, your callsign and chats included. Please send that log to `KJ7RBS@gmail.com`, whether it worked or not. **Modem → Dev Tools → Open modem log folder** shows where it is.

The program hides what your modem does not have:

{cols: 31,24,23,22}
| | PK-232, PK-900 | SCS modems | DXP38 |
| --- | --- | --- | --- |
| **FEC mode** choices | **Fast**, **Normal**, **200 baud**, or **Normal** and **Custom** | **Normal**, **Custom** | **Normal**, **Custom** |
| **Modem → XMIT Inhibit** | Yes | No | Yes |
| **Being called**, a list of stations | Yes | No | No |
| Mailbox notice | Yes | No | No |
| Listen | Yes | Yes | If its firmware has it |
| Editing the modem's settings | Yes | Yes | Yes |
| Backups of the modem's settings | Yes | Yes | No |
| Host commands in macros | Yes | Yes | No |

Where this manual names a command, it is the one a PK-232 or PK-900 gets. What the others get is at the end of Daily operation. The tooltip on each button shows the commands for the modem you have picked.

## The job it does

You use it to:

1. Open a session with the modem with **Modem → Connect**, which sets it up and enters Host Mode.
2. Monitor and send unproto traffic in the FEC window, opened with **Monitor (FEC)**.
3. Call a station with **Call (ARQ)**, or accept a station that calls you. Each link has an ARQ window.
4. Keep a Stations list of buddies, stations you have heard, stations mentioned in what you hear, and connect beacons seen this session.
5. Save a transcript to a path you choose.

The main window separates those jobs. **Modem → Connect** is the serial and Host Mode session, and so is the **Connect** button at the bottom, which is there while the modem is offline. **Call (ARQ)** is a call to a station.

## What it does not do

| Not in this program | What that means on the air |
| --- | --- |
| File transfer | There is no file-send screen |
| BBS, MailDrop, or Winlink | TMail is only a notice that can turn the mailbox off |
| Encryption | Text goes out as the modem sends it |
| A network client | It connects to DXKeeper on the same PC when you press **Log** in the Log QSO window. It sends nothing to the internet unless you turn on on-air reports, described under Report that you are on the air. **Help** opens its pages in your web browser |
| Any other modem | Only the ones listed above |
| More than one live ARQ link | A second call is refused while a link is up |
| Radio control | Frequency and power stay on the radio. The frequency on the main window is one you enter. It does not tune the radio |

Station identification on the air is yours. The program saves your callsigns in capitals and, on the next connect, writes them to the modem. It checks that there is a letter and a digit, and that the modem can take them. It cannot know whether a callsign is real, or yours.

## The version on the screen

Trust the version the running program shows.

| Where you look | What it shows |
| --- | --- |
| **Help → About**, the line `Version` | `0.0.124`, or `dev` |
| Window titles | `PactorRATT_Alpha`, `FEC — PactorRATT`, or `W1AW — ARQ — PactorRATT`, then a space and that same tag |
| The startup dialog, the Build line | The same tag, plus a build time |

`0.0.124` is the operator-facing version of a packaged jar. `dev` means this run did not come from a packaged jar. Other numbers that appear in project files are not the version on the screen. That includes a Maven version of `0.1.0-SNAPSHOT`, older notes that say Build 46, and older notes that say `b105`.

## Help shown in the program

The first three open in your web browser, so they need the internet.

{cols: 28,72}
| In the menu **Help** | What it opens |
| --- | --- |
| **Quick start** | The quick start guide for the modem that is picked. Gray for a DXP38, which has none yet |
| **Operator manual** | This manual |
| **Stations on the air** | The public list of stations that report themselves. See Report that you are on the air |
| **About** | A window with the version, the modems, and where to get help |

`About PactorRATT_Alpha` shows:

{cols: 22,78}
| Line | Text |
| --- | --- |
| Tested with, Untested | The modems this version can use |
| License | `AGPL-3.0` |
| Support | `KJ7RBS@gmail.com` |
| Website | `pactorratt.weebly.com` |
| Discord | `discord.gg/TkTw2ZBWcc` |
| GitHub | `github.com/ninjafairy/PactorRATT_Alpha/issues` |

A click on one of the last three opens it.

The license named in the product is the GNU Affero General Public License, version 3. The license text ships with the program. This manual does not restate it.

The warning about firmware the program does not know, and the question about an untested modem, name the same support address.

# How the pieces fit

You type and read. PactorRATT talks to one modem. The modem keys the radio and runs Pactor. The program never addresses the radio itself.

## From you to the radio

![Operator to PactorRATT to the modem to the radio. The modem keys the radio. PactorRATT does not set frequency or power.](assets/signal-path.png)

The COM port is the only device the program opens. A USB modem has one too. The default serial setting is the one that suits the modem you pick, for most of them 9600 8N1 with no flow control. Host Mode is the modem's machine protocol: framed blocks, used instead of the human `cmd:` prompt. The program enters it during **Modem → Connect** and leaves it on a normal disconnect or exit.

One program process draws the windows and owns one serial port. Commands and chat blocks are sent one at a time. The modem is expected to accept each one before the next goes out. A chat block is given about two seconds to be accepted. A long text goes to a PK-232 in blocks of at most 330 characters. That acceptance means the modem took the block. It does not mean the other station has displayed it.

Text you sent is gray by default. Text from the other station is black by default. You can change both colors.

## Words the screen uses

| Word on the screen | Meaning for the operator |
| --- | --- |
| Host Mode | The session **Modem → Connect** opens. **File → Exit** and **Modem → Disconnect** leave it |
| Idle | No listen window and no link. After setup the modem is in Pactor standby, Host `Pt` |
| Listen | **Monitor (FEC)** is on. The modem was told to listen with Host `PN` when it was in standby |
| FEC | Unproto send in progress. The FEC command is Host `PD` |
| ARQ | A linked two-station QSO. The call command is Host `PG` |
| ISS | You are the sending station. Committed text goes to the modem |
| IRS | You are the receiving station. Committed text waits on screen |
| Changeover, CHO | Hand the link to the other station. The control character is CTRL-Z |
| Waiting to send | Text this program is holding until it is your turn. It is separate from the modem's own transmit buffer |
| Long path | Calls over the long path. Session only |
| Pactor Callsign | Your callsign in Pactor. Other stations see it, and the program goes by it |
| Callsign | In the settings, your callsign for what isn't Pactor, such as packet. Only a PK-232 or PK-900 has one. On the main window, the station you want to call |

Host commands are case-sensitive. `Pt` and a different case are not the same command.

# Install

There is no installer. You place a jar in a folder you can write to, and you start it with Java. The first successful run creates `config` next to that jar.

## What you need

| Requirement | What this program expects |
| --- | --- |
| Java | Java 21 or newer. The build is Java 21. The warning dialog shows the version that is running. The program does not itself refuse an older Java |
| A jar | `PactorRATT_Alpha.jar`. There is no bundled runtime in this tree |
| A writable folder | The folder that contains the jar. The lock file is created there |
| A modem | One of those in What PactorRATT is, with Pactor firmware. The main window still opens with none connected |
| Your license | Assumed. There is no login, license key, or radio-control program |

No audio device is used. No network port is opened. **Log QSO** connects to DXKeeper's port 52001 on the same PC. On-air reports, off by default, need an internet connection.

The project README names `Java_Troubleshooter.jar` and a launcher spelled `PactoRATT_Launcher-v1`. Neither one is in this tree. This manual documents the `java -jar` command from the README and from `Run.txt`. It does not describe that separate launcher.

The documented launch scripts in this tree are Windows commands. The program does not check the operating system.

## Place the jar and start it

1. Install Java 21 or newer so that `java` runs from a command prompt.
2. Put `PactorRATT_Alpha.jar` in a folder you can write to. The file name may end in the build number, such as `PactorRATT_Alpha_0.0.124.jar`. That folder is the program's home. A second copy of the jar in another folder is a different home, with its own `config`.
3. Start it with this command, using the real path of your jar:

```
java --enable-native-access=ALL-UNNAMED -jar "C:\path\to\PactorRATT_Alpha.jar"
```

The flag is part of the documented command. The serial library loads native code, and current Java wants that permission named on the command line. The jar's manifest carries the same setting. Use the command as written.

`Run.txt` is a PowerShell form of that command that starts the newest jar under `Builds`. The README shows the same flag for a jar in that folder and, after a source build, for the jar under `target`. Building from source needs a JDK and Maven. That is outside this manual. If you already have the jar, you do not need Maven.

The program ignores anything you add after the jar name. There is no operator command line.

## Where config appears

The home folder is the folder that contains the running jar. Config is created there, not in a user profile and not in Program Files.

```
folder that contains the jar
    PactorRATT_Alpha.jar
    PactorRATT.lock
    PactorRATT.status
    config\
        settings.json, buddies.json, and other lists
        modems\
            a folder for each modem you have used
```

`config\settings.json` is not created by the act of showing the warning. It is created the first time the program saves: a settings save, a CQ save, a change to the debug checkbox, **Reset window locations**, **Save** in the check-settings window, or a normal exit. Cancelling the warning writes nothing.

If you launch the program in a way that is not a jar, the home folder is the working directory. The operator path in this manual is the jar command above.

## One copy per folder

The program takes `PactorRATT.lock` in the home folder and holds it until the process ends. On Windows that includes a crash: the lock is released when the process is gone.

| Situation | What you see |
| --- | --- |
| This folder's copy is already running | Dialog title `Already running`, text `PactorRATT is already running from this folder.`, then the process exits with code 10. Nothing else is written |
| The lock cannot be taken for another reason | A short dialog, `config\startup-error.log` if the folder can be written, exit code 1 |
| Two homes, one COM port | Each copy starts. The second open of that port fails |

Exit code 0 is a clean quit, including **Don't break my stuff** and a normal **File → Exit**.

# First start

The first start asks you to accept the warning, asks for your callsign, then opens the main window and the settings for your modem. Pick the modem and its COM port, press **Save**, and it connects.

## What happens, in order

1. The program takes the lock in the jar's folder.
2. It reads `config\settings.json` if that file is already there. A missing file uses every default.
3. It shows `PactorRATT_Alpha — Warning`.
4. If you continue, and the file exists but an on-air or modem setting is missing or unreadable, it shows `PactorRATT — Check settings`.
5. If no **Pactor Callsign** is saved, as on a new installation, it shows `PactorRATT — Your callsign`.
6. It opens the main window. The title is `PactorRATT_Alpha` plus the build tag.
7. After the window is up, it writes `PactorRATT.status` with `ready=true`.
8. If **Open the FEC window once connected** is on, it arms listen for the next successful connect this launch.
9. If **Connect to the modem** is on, it runs **Modem → Connect**.

Both of those options default to on. On a brand-new folder there is no COM port yet, so the settings open on the page **Modem**. Pick your modem and its COM port. **Save** connects right away. **Cancel** leaves the modem offline, and **Modem → Connect** opens the same page again.

While the modem is offline, the bottom of the main window shows `Modem offline`, with a **Connect** button beside it. **Call (ARQ)** and **Monitor (FEC)** stay disabled until it is connected. Their hover text is `Connect to the modem first`.

## The warning buttons

| Button | Result |
| --- | --- |
| **Don't break my stuff** | Exits before anything is sent to the modem. Default button |
| **Risk it for the Biscuit** | Continues the startup steps above, up to the main window |
| Close box | Does nothing on this dialog |

## Your callsign at the first start

PactorRATT does not start without your callsign. While none is saved, `PactorRATT — Your callsign` asks for it:

:::dialog Your callsign
PactorRATT needs your callsign to start. You can change it later under Settings → Program.
:::

1. Type your callsign in **Callsign**. An SSID can be in it, such as `N0CALL-7`.
2. **Pactor Callsign** is filled in from it while you type, without the SSID. Change it if you use another one on the air, such as `N0CALL/P`.
3. **Save** saves both. **Exit** or the close box quits.

What each one is for is under Your two callsigns, in Connecting the modem.

The bottom of the main window then shows `Modem offline`, `Idle`, and a dash where your callsign will be. `Modem offline` and `Modem connecting…` pulse, so you can see that the window is still working.

## If settings are missing

A missing `settings.json` is a fresh start. Defaults are used, and only your callsign is asked for.

If the file is present and a prompted setting is missing, blank in the JSON sense (`null`), the wrong JSON type, or not one of the allowed choices, the dialog `PactorRATT — Check settings` opens. An empty string is a real value. An empty **Pactor Callsign** has the window of its own described above.

The dialog says:

:::dialog Check-settings dialog
Some settings in config\settings.json are missing or couldn't be read. They affect what PactorRATT sends on the air or how it talks to the modem, so check them before going on. Each is filled in with its default.
:::

| Button | Result |
| --- | --- |
| **Save** | Writes `settings.json` immediately and continues |
| **Exit** | Quits |
| Close box | Quits |

Settings that only affect appearance take their default quietly when the key is bad. The full split is in Settings.

If the file is not JSON the program can read, it is set aside as `config\settings.bad.json`, replacing any older bad copy, and a warning titled `Settings not readable` is shown. The run continues on defaults. If the bad file cannot be moved aside, this run will not overwrite it.

## What happens by itself at each start

| Option | Default | What it does |
| --- | --- | --- |
| **Connect to the modem** | On | After the main window opens, runs **Modem → Connect** |
| **Open the FEC window once connected** | On | After that connect succeeds, opens the FEC window once this launch, and listens |

Both are in the settings, on the page **Connecting**, after **When PactorRATT starts**. They apply to the next launch after you change them. They do not connect by themselves if you turn them on in the middle of a session.

Before you rely on them, pick your modem and its COM port under **Settings → Modem…**, then **Save**. The rest is already right for the modem you pick.

**Settings → Program…** has your callsigns. They are stored when you save. The modem gets them on the next **Modem → Connect**, not at the moment you press **Save**.

# Connecting the modem

**Modem → Connect** opens the port, checks what is there, backs up its settings, sets it up, and enters Host Mode. **Call (ARQ)** does none of that. It places a call on a modem that is already connected.

## Choose the modem and the COM port

**Settings → Modem…** opens the settings on the page **Modem**. **Modem** at the top is which modem you have. Another one can only be picked while disconnected. Each modem keeps its own port and options. Below it is how the modem is reached:

| Control | Choices | Default |
| --- | --- | --- |
| **COM port** | The ports of this PC, with the names Windows has for them | The only port, if there is just one. Otherwise none |
| **Baud** | 300, 600, 1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200, and 829440 for the P4dragon | 9600. 115200 for the PTC-IIusb and PTC-IIIusb, 829440 for the P4dragon |
| **Data bits** | 7 or 8 | 8 |
| **Stop bits** | 1 or 2 | 1 |
| **Parity** | **None**, **Even**, **Odd** | **None** |
| **Flow control** | **None**, **RTS/CTS**, **XON/XOFF** | **None**. **RTS/CTS** for the DXP38 |

The list leaves out ports that are never a modem, such as Intel's port for remote management and that of a GPS receiver. If yours is missing all the same, pick **Show all ports** at the end of the list. The list looks for ports each time you open it, so a modem you plug in now is there the next time you open it.

If the port you saved isn't on this PC now, for example because its USB cable is out, the box says **Select a port**. Plug the modem in and pick its port again before you press **Save**: **Save** keeps what the box shows, and without a port the modem can't connect.

Then come the modem's own options:

| Modem | Options |
| --- | --- |
| PK-232 and PK-900 | **Wrap lines after**, **Switch XMIT Inhibit off**, and **Show the modem's startup text** |
| SCS modems | **Highest Pactor level**, **PSK audio level (mV)**, and **FSK audio level (mV)**. An empty level leaves the modem's own |
| DXP38 | None |

They are described in Settings, and take effect at the next connect. **Edit modem settings…** is described below.

**Save** writes the settings. If you changed how the modem is reached while it is connected or still connecting, **Save** disconnects it, and asks first during a link. A change of its own options does not. **Cancel** closes without writing.

Use the defaults unless you already know the modem is set otherwise. A PK-232 finds a speed from 110 through 9600 by itself. A PTC finds the speed once, when it is switched on, so switch it off and on after you change the baud rate. The DXP38 always uses 9600 8N1.

## Connect

1. Confirm the radio is on the frequency you intend, at the power you intend, and that you are at the station.
2. **Modem → Connect**, or **Connect** at the bottom of the main window. The button is there while the modem is offline.
3. The bottom of the main window shows `Modem connecting…`, then `Modem connected`. That takes about 10 seconds with a PK-232, and 5 to 10 with a PTC at 9600 baud.
4. Your callsign appears beside it, as the modem has it.
5. If listen was armed, or **Monitor (FEC)** is already checked, the program opens listen when the mode allows it.

While no port is picked, **Connect** opens the settings instead, and **Save** there connects. A callsign that the modem cannot take produces a message that says why, and nothing is sent to the modem. A connect right after a disconnect waits until the modem has its settings back.

What happens with a PK-232 or PK-900:

1. Opens the COM port with the saved baud, data bits, parity, stop bits, and flow control.
2. Sends one asterisk, with no Enter, and waits for a quiet line. It gives up after 15 seconds. The sign-on text is shown only when **Show the modem's startup text** is on. That option is off by default.
3. Probes for Host Mode. If the probe fails, it sends `AWLEN 8`, `PARITY 0`, `8BITCONV ON`, `RESTART`, another asterisk, and `HOST ON`, then probes again. `RESTART` is not sent when the modem is already in Host Mode.
4. Reads the firmware fingerprint and applies the compatibility rules below.
5. Reads the modem's own settings, the ones that matter for Pactor, and saves them as a backup. If the last session ended without a disconnect, what it left changed goes back first.
6. Sets your callsigns, what the program needs, and what you have chosen, but only where the modem has something else. Each setting is read back.
7. Sends `XOY` if **Switch XMIT Inhibit off** is on, and then the Host commands of your own, if you have any.
8. On success, shows `Modem connected`, and reads MYPTCALL (`Mf`) for the callsign beside it, or MYCALL (`ML`) if that is empty, and `XO` for **Modem → XMIT Inhibit**. If XMITOK is OFF, it shows `XMIT Inhibit on` instead.

If **Show the modem's startup text** is on, a window `Modem firmware and hardware` also appears and closes after about 4 seconds, or when you press **OK**.

An SCS modem goes the same way, but its settings are read and set at its own prompt before it enters Host Mode. If it is in a call, a link, or a transmission that PactorRATT did not start, the program leaves it alone and says so. A DXP38 has no backup, because it cannot show its settings. It gets the program's settings at each connect.

## What connect changes on the modem

Only for the time of the connection, except your callsigns in a PK-232 or PK-900. A PK-232 or PK-900 gets these where it has something else:

| Setting | While connected |
| --- | --- |
| `HPOLL`, `EAS`, `WORDOUT`, `TRACE`, `WIDESHFT`, `ARXTOR` | Off |
| `UBIT 10`, `UBIT 11` | On, so that the modem reports each change of its state |
| `MYPTCALL` | **Pactor Callsign**. It stays in the modem after you disconnect |
| `MYCALL` | **Callsign**, unless that is empty. It stays in the modem after you disconnect |
| `ACRDISP` | **Wrap lines after**. Default 80 |
| `RECEIVE`, `PTOVER` | The standard characters, because the program sends them |
| `CWID`, `HEREIS`, `TIME`, `CANLINE` | The standard characters, which the program takes out of your text so that they set nothing off |
| `PT200`, `PTHUFF` | 200 baud and compression, both on unless you change them |
| `RADIO`, only on a PK-900 | Port 2 off, because Pactor only works on port 1 |
| `MODEM`, only on a PK-900 | 4 on port 1, which its manual recommends for Pactor |

An SCS modem gets these where it has something else:

| Setting | While connected |
| --- | --- |
| `MYCALL` | **Pactor Callsign**. The modem gets its own back when you disconnect |
| `MYLEVEL` | **Highest Pactor level**. Without a license in the modem, no more than Pactor-II |
| `PSKAMPL`, `FSKAMPL` | The audio levels, only if you have set them |
| `TONES` | 4, because Pactor-III does not work with the factory value |
| `BOX`, `REMOTE`, `CMSG`, `HCR`, `PDUPLEX`, `ARX`, `LOCK` | Off |
| `MAXERR` | 254, only if the modem has 255. With 255 a call that nobody answers would never end |
| `LISTEN`, `STATUS` | As the program needs them |

Whatever you choose in the settings editor counts instead of `TONES` 4 and `MODEM` 4. A modem that does not take one of them keeps its own.

## Your two callsigns

**Settings → Program…** has two, because a PK-232 and a PK-900 have two.

{cols: 16,42,42}
| | Callsign | Pactor Callsign |
| --- | --- | --- |
| **What for** | What isn't Pactor: packet, and the Morse ID of a PK-232. PactorRATT itself does not use it | Pactor. Other stations see it, and everything else in the program goes by it |
| **Can be empty** | Yes. The modem then keeps the one it has | No |
| **PK-232** | `MYCALL`: one callsign of up to 6 letters and digits, with or without an SSID from `-0` to `-15`, such as `KJ7RBS-7` | `MYPTCALL`: up to 8 characters, punctuation too, such as `K6RFK/ZL` |
| **PK-900** | `MYCALL`: the same, or one for each radio port with a slash between them, such as `AA6DW/AA6DW` or `AA6DW/AA6DW-1`. A single one is for port 1, and port 2 keeps its own | `MYPTCALL`: as on a PK-232 |
| **SCS modems** | Gray, because these modems have only one callsign | `MYCALL`: 2 to 8 letters, digits, `/` and `-` |
| **HAL DXP38** | Gray, for the same reason | Up to 8 letters, digits, `/` and `-` |

**While Pactor Callsign is empty,** it is filled in from **Callsign** as you type, and only with the callsign itself: `AA6DW/AA6DW` becomes `AA6DW`, and `KJ7RBS-7` becomes `KJ7RBS`. After that it only changes when you change it.

**A portable callsign,** such as `N7ML/P` or `ZL/K6RFK`, only goes in **Pactor Callsign**. In **Callsign** a PK-900 would take what is behind the slash for the callsign of radio port 2. Other stations see all of it. Your log and on-air reports get only the callsign, `N7ML` or `K6RFK`.

**A callsign that the modem cannot take** is refused when you save, with the reason, and so is another modem that cannot take the callsigns you have. Nothing is saved then, and the page **Station** comes up so that you can change them. **Modem → Connect** checks them once more.

**After you disconnect,** a PK-232 or PK-900 keeps both, so another program or a terminal finds your callsigns in it. An SCS modem gets its own callsign back. A DXP38 has yours until it is switched off.

**From an older version,** your callsign is used for both the first time you start this one, without an SSID or a second callsign in **Pactor Callsign**. You do not have to do anything. If you go back to that version, it uses your **Pactor Callsign**.

## Edit the modem's settings

**Edit modem settings…**, on the page **Modem** of the settings, lists those that matter for Pactor. You do not have to change any to get on the air. To see fewer, type a part of a name in **Find**, such as `delay`.

| Column | What it shows |
| --- | --- |
| **Setting**, **Modem's name** | What it is, and what the modem's manual calls it |
| **On the modem** | What the modem itself had at the last connect. Empty before the first one |
| **For PactorRATT** | What is used while connected. What you have chosen is **bold**. `the modem's own` means that it is left alone. You can change a value marked `(PactorRATT's default)`, but not one marked `(set by PactorRATT)` |
| **Factory** | What the modem had when it was new |

Click a setting to change it. The window that opens has the text of the modem's manual, what is allowed, and a box for the new value. **Save** keeps it. **Use the modem's own**, or **Use PactorRATT's** for a setting the program sets by itself, takes your choice back. The line at the bottom says whether the modem has it now, or gets it at the next connect.

### Locked settings

A gray setting with a lock cannot be changed. Click it to see why. There are two kinds:

- **PactorRATT does not work with another value,** or the setting is in another window, such as your callsigns. These always stay locked.
- **Another value can cause trouble.** Tick **Unlock risky settings** below the list to change these. A question tells you what that means, and each setting says what can go wrong.

| Modem | Risky settings |
| --- | --- |
| PK-900 | `MODEM`, `MARK`, `SPACE`, `UBIT 0`, `UBIT 17`, `SQUELCH` |
| SCS modems | `TONES`, `MARK`, `SPACE`, `PHASE` |
| DXP38 | `TONES`, `FILTER`, `+? OVER` |

The PK-232 has none, so its window has no box. The box is off again each time you open the window. What you changed stays in use at every connect, shows in orange, and you can take it back at any time without the box.

`BOX`, `REMOTE`, `CMSG`, `CTEXT`, `HCR`, `PDUPLEX` and `PDTIMER` on the SCS modems are locked for now, because nobody has tried other values on a real modem yet. The P4dragon's list does not have all of them.

### Backups and the file

**Restore a backup…** is for a modem that has lost its settings, for example because its battery ran out. Disconnect first. PactorRATT keeps what the modem had at the last five connects. Pick one, press **Compare with the modem**, untick what should stay, and press **Restore**. This changes the modem's own settings for good. What it has at that moment is backed up first.

The DXP38 has no column **On the modem** and no backups.

Your choices are in `init.ini` in the modem's folder, one on a line under `[INIT]`, such as `ADELAY = 4`. You can also write them there by hand. A line that cannot be used is named in a message titled `Modem settings not used`, and the connect goes on.

### Host commands of your own

Only for a PK-232 or PK-900. Under `[COMMANDS]` in the same `init.ini` you can write Host commands that are sent at the end of every connect.

| In the file | On the wire |
| --- | --- |
| Two-character command, then one space, then a payload | The first space is removed. `MP 25` is sent as `MP25` |
| A command with no payload | The two characters only. `Pt` stays `Pt` |
| Extra spaces | A warning, then the collapsed command is sent |
| `OP`, `MM`, or `AE` | Skipped, with a warning. They are not sent |
| A line shorter than two characters | Skipped, with a warning |
| A command the modem refuses | The connect stops, with a message that begins `Your command failed:` |

What such a command changes is put back at a disconnect only if it is one of the settings in the editor.

Versions before 0.0.122 had these lines in `config\config.ini`. They are copied to `init.ini` once, when that file is made. After that `config.ini` is not used any more, and it is not deleted.

## If the modem is not recognized

The fingerprint of a PK-232 or PK-900 is four bytes read from the modem. You do not type it.

| Result | What you see | What connect does |
| --- | --- | --- |
| Known firmware: PK-232 v7.0, v7.0a, v7.1, or v7.2, or PK-900 v7.0, v7.1, or of March 1996 | With **Show the modem's startup text** on, the firmware window | Continues |
| The other PK modem, for example a PK-900 while PK-232 is picked | `Unsupported modem`, and `Pick PK-900 under Settings → Modem, then connect.` | Stops. Nothing is changed |
| Older firmware, or firmware without Pactor | `Unsupported modem`. The text says that Pactor is not available, and shows the fingerprint. Some firmware of 1993 has an `N` after its date and came without Pactor | Stops. Nothing is changed |
| Any fingerprint the program does not list | `Modem compatibility warning`. The dialog says `You may continue at your own risk.` and asks you to email the fingerprint | **Yes** continues. **No**, or closing the dialog, cancels |

An SCS modem says which model it is. If it is another one than you picked, the message names it: with **Settings → Modem…** you can pick that one.

If a PK-232 or PK-900 does not get into Host Mode, the dialog is titled `Modem connection failed` and the message is `Could not enter Host Mode.` Check that the modem is on, that the port is the right one, and that the baud matches. If **Debug Monitor** or **Status Monitor** is open, the port can stay open after this failure. Close those windows, or use **Modem → Disconnect**, before you try again. An SCS modem or a DXP38 that does not answer gives a message that begins `No answer from a`, with what to check.

After a successful connect, if listen turns on, the program queries the mode. From Pactor standby (`Pt`) it sends `PN`. If the modem is already in Pactor listen (`PN`), it leaves it. Any other mode closes the FEC window and reports `Listen was not turned on.` and `The modem is not in Pactor standby.` together with `Current mode:` and the mode name.

While **Monitor (FEC)** is on, the modem goes back to listen after each FEC send, link, and unanswered call.

## While it is connected

The program notices when the modem no longer does what the screen says. It asks an SCS modem and a DXP38 all the time. It asks a PK-232 and PK-900 every 15 seconds:

| What the program finds | What it does |
| --- | --- |
| A call or link is over, and the modem's message about it was lost | Ends it on the screen, and turns Listen back on |
| Listen is on, but the modem is in standby | Turns Listen back on |
| For a minute, the modem is in a call, a link, or FEC that the program knows nothing of | One warning titled `The modem may be transmitting`. Nothing is stopped. This can also be a call you started with a macro of your own |
| No answer, three times in a row | The connection counts as lost. During a call, a link, or FEC it first tells the modem to stop, in case it still hears |

# Daily operation

This is the normal loop: connect, listen or call, talk, hand the link over, disconnect, save if you want the text, and exit through the menu.

## The check for new modem firmware

Only a PK-232 or PK-900 needs this check. The first time you connect one whose firmware this copy of the program has not seen, a message titled `New modem firmware` appears near the end of the connect. The program is about to find out how that modem sends FEC. Most PK-232s have a fault: they ignore how many times you ask them to repeat each packet. The choices on the FEC window depend on it.

1. If your radio is keyed by VOX, turn VOX or the radio off. The program turns **XMIT Inhibit** on for the check, so the modem does not key the PTT line, but it still makes sound.
2. Click **OK**. The modem sends 32 random characters. That takes about 4 seconds with the fault and 12 without.
3. **XMIT Inhibit** goes back to what it was, and a notice titled `Modem firmware checked` says what was found.

The result is kept in `config\pk232-pd-check.txt`, or in `pd-check.txt` in the PK-900's folder, by firmware date and hardware byte, so this happens once for each firmware. If the answer was not clear, nothing is kept and the check runs again at the next connect. To have a firmware checked again, delete its line. If you fit a chip with changed firmware that still carries the old date, the program cannot tell it from the old chip and uses the old result. Run **Modem → Dev Tools → PD bug check…** once, with no radio on the air. **Modem → Disconnect** during the check stops the modem and puts **XMIT Inhibit** back.

## Monitor and send FEC

1. With the modem connected, press **Monitor (FEC)**. The FEC window opens, and the mode at the bottom of the main window becomes `Listen`.
2. Type in **Compose**. **Enter** starts a new line there, and nothing goes out yet.
3. Choose how to send it under **FEC mode**, then press **Send FEC**. That sends all of Compose.

**Only Send FEC and CQ send your text** in this window. **Enter** does not, and a macro's `>` line only lands in Compose.

**Send FEC** takes the text out of Compose, sends the FEC command, waits until the modem is ready, sends the text, and ends with CTRL-D. The wait is usually under a tenth of a second. The text is painted in the transcript once the modem has taken it. While that send is in progress the mode on the main window reads `FEC`, and you can already type the next text.

**FEC mode** shows what your modem can do. Nearly every PK-232 gets these three:

| FEC mode | What goes out | Command sent |
| --- | --- | --- |
| **Fast** | 100 baud, each packet once | `PD1,1` |
| **Normal** | 100 baud, each packet twice | `PD` |
| **200 baud** | 200 baud, each packet twice | `PD2,2` |

A PK-232 whose firmware uses the repeat count gets these two:

| FEC mode | What goes out | Command sent |
| --- | --- | --- |
| **Normal** | 100 baud, each packet twice | `PD` |
| **Custom** | What you chose with **Change…** | `PD1,1` to `PD2,5` |

An SCS modem and a DXP38 have **Normal** and **Custom** too.

**Change…** opens `Custom FEC`. **Save** keeps it, selects **Custom**, and shows it beside the button, such as `Custom: P-I 200, x3`. The window only offers what your modem can do, and says who can read it. P-I is Pactor-I, which every Pactor station can read.

| In Custom FEC | PK-232, PK-900 | SCS modems | DXP38 |
| --- | --- | --- | --- |
| **Level** | Pactor-I | From Pactor-I up to what the modem has | Pactor-I |
| **Speed** | 100 or 200 baud | 100 to 800 baud, or a speed level from Pactor-III on | 100 or 200 baud |
| **Cycle** | | Short or long, from Pactor-II on | |
| **Send each packet** | Once to 5 times | Once to 5 times | 2 to 5 times |

Your custom FEC is saved for each modem. Which button is selected is not: **Normal** is selected each time the window opens.

While the FEC window is open, pressing **Monitor (FEC)** again does not turn listen off. It minimizes or restores the window and leaves the button checked. Close the FEC window to leave listen. If the modem is in `PN`, closing the window sends `Pt`. The program does not send `PN` or `Pt` while a live ARQ link exists.

To stop a FEC send that is already in progress, press **Abort**, then press it again while the button reads **Press** or **Again**. That control is enabled only during a FEC send.

If **Close the FEC window** is off in the settings, on the page **Connecting**, a new ARQ link minimizes the FEC window and marks it inactive. If that option is on, the FEC window closes and Listen is unchecked. Nothing is sent to the modem about that until the link ends.

Inbound text with no live FEC window and no live ARQ window is not shown.

## Call CQ

1. Right-click **CQ** on the FEC window. **Edit CQ…** in the settings, on the page **Canned text**, opens the same window.
2. Write your **CQ text**. Set **Repeat** from 1 to 10, and write a **Footer** if you want something after the repeated text, such as your grid square. **Preview** shows what goes out. **Save** writes `settings.json` immediately.
3. Left-click **CQ**. From now on that is all it takes.

CQ sends that text, repeated, then the footer once. It leaves Compose alone. A newline is placed between copies when the text does not already end with one. If the text is blank, the footer is sent once. If both are blank, nothing is sent and the notice reads `CQ — there is no CQ text yet. Right-click CQ to write one.`

**Send as** has the same choices as **FEC mode**, but it is only for CQ, and it is saved. The choice on the FEC window has no effect on a CQ. It starts as **Normal**. If the connected modem cannot do what you saved, the CQ goes out as **Normal**, and your choice is kept for a modem that can. The tooltip on **CQ** says how it will go out.

## Call a station

1. Type the other station's callsign in **Callsign**, or click it in **Stations**, which fills it in.
2. For a long-path call, check **Long path**. Typing a `!` before the callsign does the same, and that is how the modem is told. The field is not rewritten. The checkbox is not saved, and it starts off each launch.
3. Press **Call (ARQ)**.

A double-click on a station calls it at once. So does **Call** in its right-click menu.

The program sends Host `PG` plus the callsign. The ARQ window does not open when `PG` is accepted. It opens when the modem reports the link, a connected message. The window title starts with the other station, such as `W1AW — ARQ — PactorRATT`, or `W1AW via long path`.

While the call is going out, the top of the main window shows `Calling` and the callsign, with a **Cancel** button, and a dialog titled `Calling` shows **Abort**. Cancel, Abort, and closing that dialog all do the same thing: Host `TC`, then `RC`. The buttons read **Stopping…** until the modem reports that it has stopped. If it does not, a message says so, and you can press **Cancel** again. The tooltip says `Stop calling (TC, then RC)`.

That line changes to the callsign plus `no answer` when the modem gives up. A PK-232 calls for 60 seconds and an SCS modem for about a minute and a half, unless you change that in its settings. If the modem never says that it gave up, the line changes by itself once that time has passed. Cancel is then gone. Neither of those paths sends an abort. If **Monitor (FEC)** is on, the modem goes back to listen once it has given up. Watch the radio. If it is still transmitting, use **Modem → Disconnect** and stay with it.

A blank callsign produces `Enter the callsign of the station to call.` A call while a link is already up produces `An ARQ link is already active.` **Enter** in the **Callsign** field does not call.

### A station with another kind of modem

The PK modems and the SCS modems put their signal in a different place above the dial. With both dials on the same number they usually miss each other. On upper sideband:

| Modem | Middle of its signal |
| --- | --- |
| PK-232, PK-900, DXP38 | 2,210 Hz above the dial, 2,200 for the DXP38 |
| SCS modem with PactorRATT, or with `TONES` 4 | 1,500 Hz above the dial |
| SCS modem with another program and `TONES` 0, as it comes from the factory | 1,300 Hz above the dial |

So with a PK-232, set the dial 710 Hz lower than a station whose SCS modem has `TONES` 4. With the SCS modem, set it 710 Hz higher than the PK-232's. The tones of a PK-232 cannot be moved.

## Answer a call

You do not press **Call (ARQ)** to answer. When the modem reports a connected link and no ARQ window is already the live one, the ARQ window opens.

If **Away** is checked on the FEC window, the away message is placed in **Waiting to send** of the new window. It is not sent by the check itself. It goes out when that window is sending (ISS). **Away** is not saved. The program unchecks it when an outbound call starts.

## Chat while linked

The row at the bottom of the ARQ window starts with `Sending (ISS)` or `Receiving (IRS)`. On a new link it reads `Checking…` until the modem says which, usually well under a second.

| You are | What **Send** and **Enter** do |
| --- | --- |
| IRS, still checking, or a changeover is pending | The text goes to **Waiting to send**. It is not given to the modem yet |
| ISS | What waits is painted in the transcript and sent. What you type while you remain ISS is painted and sent immediately |

**Send** takes the whole Compose box. What **Enter** does is under **Enter key** in the settings, on the page **Chat**:

| Enter key | Enter |
| --- | --- |
| **Sends the line** | Sends one line, or puts it in **Waiting to send** |
| **Starts a new line, and Send sends all of it** | Inserts a newline |

Shift+Enter always inserts a newline. **Enter** never presses a button in this window, even if a button has the focus.

While you are IRS, or a changeover is pending, the changeover and disconnect buttons are disabled except **Abort**, **Seize link**, **Disconnect anyway**, **Save transcript**, and **Log QSO**.

Gray text has been handed to the modem. Black text, by default, is the other station. Gray does not mean the other station has displayed the line. Outbound text is sent as plain ASCII, with newlines as carriage returns, so accents and emoji arrive as `?`. Control characters the modem would act on, such as CTRL-D and CTRL-Z, are left out, so pasted text cannot disconnect you or hand the link over.

`$08` from the modem backspaces the current inbound line. It does not delete timestamps or text this program painted locally.

A block the modem does not accept stops that send. There is no automatic resend. Text that you send when the link is already over is refused with a message. What a PK-232 had not sent yet when a link ended is emptied, so the next station does not get it. A FEC send that fails puts its text back in Compose, in front of what you typed since, and does not paint it. The program also tells the modem to stop. If it does not confirm that, the notice says it may still be sending, and **Abort** stays enabled.

## Change over

Changeover hands the link to the other station. The control character is CTRL-Z. **Send what is still in Compose first**, on the page **Chat** of the settings, defaults to on. Before **Change over when sent**, **Canned changeover**, **Disconnect when sent**, and **Canned disconnect**, the program sends whatever is still in Compose and waits for the modem to accept it. It does not do that for **Change over now!** or for **Disconnect now**.

| Button | Use it when | What it sends |
| --- | --- | --- |
| **Change over when sent** | You are ISS and the modem should finish traffic it already has, then hand over | CTRL-Z. Does not send `TC` |
| **Change over now!** | You are ISS and you want the modem's transmit buffer cleared, then a hand-over | `TC`, then CTRL-Z |
| **Canned changeover** | You want the canned changeover text sent with the hand-over. Default text is `KKK` | That text, then CTRL-Z, in the same block |
| **Seize link** | You are IRS and you need to take the link | Host `AG` |

**Change over when sent** and **Change over now!** refuse while the screen says IRS. The notice tells you to use **Seize link**. After a hand-over is started, controls stay locked until you are ISS again. Typed text waits.

**Seize link** stays available during IRS and during a changeover. If **Disconnect anyway** has to take the link first and that is not accepted, the disconnect does not continue.

## Disconnect a link

CTRL-D is the disconnect control character. Pick the button that matches how much traffic you still want sent.

| Button | What it does |
| --- | --- |
| **Disconnect when sent** | Sends what is in **Waiting to send**, then CTRL-D. With **Send what is still in Compose first** on, Compose goes out too |
| **Disconnect now** | `TC`, then CTRL-D |
| **Canned disconnect** | Canned disconnect text, default `SK`, then CTRL-D |
| **Disconnect anyway** | Stays available while you are IRS, during a changeover, on a dead link, and if the Host session is already closed. If the screen says IRS, it sends `AG` first. Then `TC`, then CTRL-D |
| **Save transcript** | Saves the screen text. Does not disconnect |

Closing the ARQ window is a different disconnect from those buttons. The dialog is titled `Close connection`:

| Choice | What happens |
| --- | --- |
| **Disconnect** | If you are IRS, `AG` first. Then `TC`, then a sign-off `de CALL SK` and CTRL-D |
| **Abort** | One click runs the abort sequence. You do not need the two-press button. The window closes once the link is down. If the abort fails, it stays open and says so |
| **Cancel** | The window stays. **Enter** and **Esc** do the same |

That sign-off has your callsign as it is on the air, such as `N7ML/P`. The window is not removed at the instant you press **Disconnect**. It closes when the link ends.

After a call or a link, an SCS modem sends your callsign in Morse, unless its `CWID` setting is off. That takes a few seconds.

**Modem → Disconnect** stops a call, link, or FEC send with `TC` and `RC`, gives the modem its own settings back, leaves Host Mode, and closes the port without exiting the program. During a link it asks first, and the ARQ window is then marked dead. If the modem does not confirm that it has stopped, a warning says so. The main window then shows `Modem offline`, and **Call (ARQ)** and **Monitor (FEC)** are disabled again.

## Abort

Abort is the stop control. It is not the same as disconnect.

| Where | How you start it | What it sends |
| --- | --- | --- |
| **Abort** on the ARQ or FEC window | Two presses within 5 seconds. The button alternates **Press** and **Again**, then returns to **Abort** if you do not confirm | Up to 10 tries of `TC`, a short wait, `RC`, a short wait, then a mode query |
| **Abort** on the exit dialog or the close-connection dialog | One click | The same 10-try sequence |
| **Abort** on the Calling dialog, or **Cancel** on the main window | One click | `TC`, then `RC`, up to 4 times until the modem reports that it has stopped. This only applies while the outbound call is still marked in progress |

FEC **Abort** is enabled only while this program is in a FEC send, and not during a live ARQ link.

When the sequence works, the transcript shows `[Abort successful]` and then `[Abort sequence complete, unsent data cleared]`. That line does not empty Compose or **Waiting to send**. `TC` is aimed at the transmit buffer in the modem, not at those two boxes.

If all 10 tries fail, the transcript shows `[Abort Failure]` in red and the link is left up. The window stays live. See When something goes wrong.

## Log a contact

**Log QSO** is beside **Save transcript** on the FEC and ARQ windows. It sends one contact to your logging program. First choose the program in **Settings → Program…**, after **Logging program**. With **None**, the button is disabled. **DXKeeper** is the only program so far, and it must be open on the same PC.

The button opens a window titled `Log QSO — DXKeeper`. You can change every field, and you can go on with the contact while it is open. It stays open if the ARQ window closes.

| Field | Starts as |
| --- | --- |
| **Call** | The other station from an ARQ window. Blank from FEC |
| **Name** | The name in your buddy list, if the call is there |
| **QTH** | Blank |
| **Mode** | `Pactor`. DXKeeper stores it as `PAC` |
| **TX freq (MHz)** | The main window's frequency. A second period is left out, so `14.088.37` is logged as 14.08837 |
| **Begin (local time)** | When the ARQ link started. Blank from FEC |
| **End (local time)** | When the ARQ link ended, or now if it is still up. Now from FEC |
| **Sent**, **Received** | Blank |
| **TX band** | Worked out from **TX freq (MHz)** |
| **Power (W)** | The power in the last contact you logged |

Times are your PC's time, and DXKeeper gets them in UTC. Type a date and time such as `2026-12-21 18:32`, or a time alone such as `18:32`, which means the last time the clock read that.

**Log** needs a call, a mode, a frequency, **Begin**, and **End**. Anything else you leave blank is not sent. DXKeeper then uses its own defaults, which can include power. Your own callsign goes along by itself, without `/P` and the like. If **QTH** ends in a US state's two letters, such as `Portland ME`, DXKeeper fills in the state too.

| What you see | What it means |
| --- | --- |
| `Sent to DXKeeper: CALL.` on the notice line | DXKeeper received the contact. It never confirms that it logged one, so look in DXKeeper if you are unsure |
| `DXKeeper isn't answering, so nothing was sent.` | DXKeeper is closed, or its Base Port is not 52000. The window stays open, so you can press **Log** again |
| `The connection to DXKeeper broke.` | DXKeeper may have the contact. Look for it there before you send it again |
| A question before sending | You already sent this contact. DXKeeper would log it twice |

PactorRATT keeps no copy of a contact, and it does not remind you to log one.

## Report that you are on the air

PactorRATT can tell a server which station is on the air, for a public list. This is off until you turn it on.

1. Open **Settings → Program…** and tick **Show me on the list of stations on the air**.
2. Type your Maidenhead grid square in **Grid square**, such as `DN22rn`. The case is put right for you. With only `DN22`, `mm` is added, the middle of that square. The box can't be left empty.
3. Press **Save**.

**What becomes public:** your callsign without `/P` and the like, your grid square, the frequency, what you are doing, the type of your modem, such as PK-232, the highest Pactor level it is set up to reach, the PactorRATT build, the time, and 8 random characters that stand for this copy of the program. While you are linked, the callsign of the other station is in it too: `QSO with W1AW`. The text you send and receive is never in it.

**On-air status** is a text box that appears under the frequency on the main window while reports are on. What you write there is public too, so write it for everyone: `100W, dipole. Back at 20:00Z`. Press **Enter** to accept it. It goes out 5 seconds later and stays until you change it, also after a restart, and in the `QRT` when you go off the air. It takes up to 60 letters, digits and `. , ? ! ' - : / ( ) @ # + = % *`. Anything else can't be typed.

**The frequency** in a report is the center of your signal. PactorRATT adds the middle of the modem's tones to the dial frequency you entered, and assumes that the radio is on **USB**. On LSB or FSK the reported frequency is wrong. Keep the frequency on the main window up to date, because PactorRATT can't read it from the radio.

| When | What is reported |
| --- | --- |
| Every 5 minutes with the modem connected | `Idle`, `Listening`, or whatever is going on, such as `Calling W1AW` or `FEC` |
| 5 seconds after you change the frequency or the status text, turn Listen on or off, or a link starts or ends | The new state. Several changes in a row are one report |
| **CQ** | `CQ`, at once. It stays for 5 minutes, or until a link starts or the frequency changes |
| The modem is disconnected, PactorRATT closes, or you untick the box | `QRT`, which means off the air |

There are no reports before you have entered a frequency. A report that can't be sent is skipped without a message, with a line in the debug log. Closing PactorRATT can take up to 3 seconds longer while the last report goes out.

## Save the transcript and exit

**Save transcript** opens the system file dialog, in the folder where you saved the last one. The suggested ARQ name is `QSO with CALL on MM-dd-yy.txt`. The suggested FEC name is `FEC transcript MM-dd-yy.txt`. Dates in that name are month, day, then year, two digits each. If the suggestion is already taken, ` (2)` is added. The path you confirm is written as UTF-8 text, replacing a file already at that path. Success is the notice `Transcript saved.` A failure dialog is titled `Transcript not saved`.

The transcript is not editable. Its right-click menu has **Copy**, **Select all**, and **Clear**, which does not save first.

To quit:

1. **File → Exit**, or close the main window. Both take the same path.
2. If a call or a FEC send is going out, the program asks whether to stop it and exit. If an ARQ link is active, the dialog `Exit PactorRATT_Alpha` asks how to end it.
3. **Cancel** leaves the program open. **Enter**, **Esc**, and the close box do the same.
4. **Abort** runs the abort sequence. If the abort fails, the dialog stays and the buttons are re-enabled.
5. **Disconnect** counts from 30 down to 0. The program sends `AG` if you are IRS, then `TC`, then CTRL-D. It does not send the `de CALL SK` sign-off that the close-window disconnect sends. If the link is still up at 0, it runs abort.
6. After the link is clear, the program saves window placement and the Stations expand state, leaves Host Mode, and exits.

An exit and **Modem → Disconnect** do the same with the modem: stop it if it is sending, put back every setting that was changed, and leave Host Mode, on a PK-232 with `HON`. If `HON` is not acknowledged, three Ctrl-C bytes follow. An exit waits up to about 6 seconds for all that. What was not put back is put back at the next connect.

Do this exit, or **Modem → Disconnect**, before you leave the radio. Do not end the process from the task manager while the modem may still be transmitting.

## What the other modems are sent

The commands in this chapter are those of a PK-232 and PK-900. The others get these:

{cols: 34,33,33}
| Button | SCS modems | DXP38 |
| --- | --- | --- |
| **Monitor (FEC)** on, off | `%L 1`, `%L 0` | `$8058`, `$8048` |
| **Call (ARQ)** | `C` and the callsign | `$8019`, or `$801A` over the long path |
| **Cancel**, **Abort** | `#DD` | `$8006` |
| **Change over when sent**, **Canned changeover** | The text if any, `%Q` | The text if any, `$800C` |
| **Change over now!** | `%C`, `%Q` | `$800C` |
| **Seize link** | `%I` | `$8087` |
| **Disconnect when sent**, **Canned disconnect** | The text if any, `D` | The text if any, `$8007` |
| **Disconnect now**, **Disconnect anyway** | `%I` if IRS, `%C`, `D` | `$8007`, or `$8088` if IRS |
| **Send FEC**, **CQ** | `#U`, the text, `#D` | `$801C`, the text, `$8007` |

# Settings

Operator settings live in `config\settings.json` next to the running jar. The tables below are the settings this program reads. A key this build does not list is kept in the file and is not applied. Older files sometimes contain `fec200`, `fecRetries`, or `opPoll`. Those do nothing now. FEC speed is the **FEC mode** choice on the FEC window.

## How a file is applied

| File situation | What startup does |
| --- | --- |
| No `settings.json` | Every default. No questions. The file appears later, on the first save |
| File present, a prompted key missing or unreadable | `PactorRATT — Check settings`. **Save** writes the file |
| File present, a silent key missing or unreadable | The default is used. You are not asked |
| Empty string | Kept. You are not asked |
| File is not readable as JSON | Set aside as `settings.bad.json` when that works, then defaults |
| File readable but not strict JSON | Rewritten once as strict JSON |

**Ask?** in the tables means the check-settings dialog includes that key when the file already exists and the value is missing or unreadable. **On** and **Off** are the checkboxes. The file stores `true` and `false`.

## The settings window

**Settings → Modem…** and **Settings → Program…** open the same window, `Settings`. The first starts with the page **Modem**, the second with **Station**. **Save** keeps what is on every page, and **Cancel** drops all of it. A setting that is new in this version has a light green background, and so has the tab of its page.

| Page | What is on it |
| --- | --- |
| **Modem** | Which modem you have, how it is reached, and its own options |
| **Station** | Your callsigns, on-air reports, your grid square, and the logging program |
| **Connecting** | What happens by itself when the program or a link starts |
| **Chat** | What **Enter** does, and what the transcript shows |
| **Canned text** | The texts that a button sends, and your CQ |
| **Appearance** | Text size, colors, and the unit of the frequency |

**Save** applies nearly everything to the running session. The exceptions are in the tables: the callsigns and the page **Modem** count from the next connect, and what happens when PactorRATT starts counts from the next start.

## Modem

{cols: 20,18,16,10,36}
| Setting | Key | Default | Ask? | Takes effect |
| --- | --- | --- | --- | --- |
| Modem | `modem` | PK-232 (`pk232`) | See below | Next **Modem → Connect**. Can only be changed while disconnected |
| COM port | `comPort` | (empty) | Yes | Next **Modem → Connect**, which asks for it while it is empty. A port that isn't there fails the open |
| Baud | `baudRate` | 9600, 115200, or 829440, by modem | Yes | Next connect. Choices are in Connecting the modem |
| Data bits | `dataBits` | 8 | Yes | Next connect. Choices 7 or 8 |
| Stop bits | `stopBits` | 1 | Yes | Next connect. 1 or 2. Any other stored integer fails the open |
| Parity | `parity` | `NONE` | Yes | Next connect. `NONE`, `EVEN`, or `ODD` |
| Flow control | `flowControl` | `NONE`, or `RTS_CTS` for the DXP38 | Yes | Next connect. `NONE`, `RTS_CTS`, or `XON_XOFF` |

Only for a PK-232 or PK-900:

{cols: 20,18,16,10,36}
| Setting | Key | Default | Ask? | Takes effect |
| --- | --- | --- | --- | --- |
| Wrap lines after | `wrapColumns` | 80 characters | Yes | Next connect. If you type something that is not a whole number, the old value is kept |
| At each connect: Switch XMIT Inhibit off | `xmitEnableOnLaunch` | Off | No | Every connect. On sends `XOY`, which clears an **XMIT Inhibit** left on in the modem. An `XO N` line of your own in `init.ini` still wins. Off sends nothing |
| At each connect: Show the modem's startup text | `Display Startup` | Off | No | Next connect. Shows the modem's sign-on text and its firmware. The stored name has a space. An older alias `displayStartup` is read and dropped on save |

Only for an SCS modem:

{cols: 20,18,16,10,36}
| Setting | Key | Default | Ask? | Takes effect |
| --- | --- | --- | --- | --- |
| Highest Pactor level | `highestLevel` | The highest in the list | No | Next connect. A link starts at Pactor-I and goes as high as both stations can. Without a license in the modem, Pactor-II is the highest, except on a PTC-IIIusb or P4dragon |
| PSK audio level (mV) | `pskLevel` | (empty), which is the modem's own | No | Next connect. The transmit level for Pactor-II and above |
| FSK audio level (mV) | `fskLevel` | (empty), which is the modem's own | No | Next connect. The transmit level for Pactor-I |

The PK-232's keys are at the top level of `settings.json`. Each other modem has its keys in a group of its own, such as `ptc2`, so every modem keeps its own port.

A parity, flow, or stop value outside those names is unreadable and, because these keys are prompted, you are asked. A non-whole number for baud, data bits, or stop bits is unreadable the same way.

A file with no `modem` key is from an older version, so the PK-232 is used without asking. If the key names a modem this version does not have, you are asked before anything connects.

## Station

{cols: 20,24,13,8,35}
| Setting | Key | Default | Ask? | Takes effect |
| --- | --- | --- | --- | --- |
| Callsign | `packetCallsign` | (empty) | No | Next connect, as MYCALL of a PK-232 or PK-900, unless it is empty |
| Pactor Callsign | `callsign` | (empty) | Own window | Next connect, as the modem's callsign for Pactor. Logs, on-air reports and the sign-off use it too. While it is empty, each start asks for it |
| Show me on the list of stations on the air | `onAirReports` | Off | No | At once. Off sends `QRT`. See Report that you are on the air |
| Grid square | `gridSquare` | (empty) | No | At once. Gray, and not needed, while on-air reports are off |
| Logging program | `loggingProgram` | `none` | No | At once. `none` or `dxkeeper`. `none` disables **Log QSO** |

## Connecting

{cols: 28,22,10,8,32}
| Setting | Key | Default | Ask? | Takes effect |
| --- | --- | --- | --- | --- |
| When PactorRATT starts: Connect to the modem | `autoConnectTnc` | On | Yes | Next start |
| When PactorRATT starts: Open the FEC window once connected | `listenOnStart` | On | Yes | Next start |
| When a link starts: Close the FEC window | `closeFecOnArqLink` | Off | Yes | When an ARQ link opens. Closes FEC and turns Listen off. Nothing is sent to the modem during the link |
| When a link starts: Close older ARQ windows | `onlyOneArqWindow` | Off | No | When a new ARQ link opens, leftover ARQ windows are closed with no abort and no save. The live QSO stays up |

## Chat

{cols: 26,24,12,8,30}
| Setting | Key | Default | Ask? | Takes effect |
| --- | --- | --- | --- | --- |
| Enter key | `commitMode` | Sends the line (`LINE`) | Yes | At once, in the ARQ window. The other value is `MESSAGE`. In the FEC window **Enter** always starts a new line |
| Changeover, disconnect: Send what is still in Compose first | `sendAllOnCho` | On | Yes | At once, for the four buttons named in Daily operation |
| Time on each line | `transcriptTimestamp` | Off (`0`) | No | New lines. **Time** is hour and minute (`1`). **Date and time** (`2`) looks like 06-11-26 15:04, with the day first |
| Other stations: Hide their calls to each other | `suppressConnectFrames` | On | No | As FEC lines arrive. A new line that ends with `<C>` is removed. Lines already on screen stay. The list **Being called** still updates. Only for a PK-232 or PK-900 |

## Canned text

{cols: 20,26,12,8,34}
| Setting | Key | Default | Ask? | Takes effect |
| --- | --- | --- | --- | --- |
| Changeover | `cannedHandoverText` | `KKK` | Yes | Next **Canned changeover**. Empty is allowed |
| Disconnect | `cannedDisconnectText` | `SK` | Yes | Next **Canned disconnect** |
| Away message | `awayMsg` | (empty) | Yes | Placed in **Waiting to send** of the next new ARQ window when **Away** is checked in the FEC window. Not sent by itself |
| CQ text | `cannedCqText` | (empty) | Yes | Next **CQ**. Newlines are kept |
| Repeat | `cqRepeat` | 1 | Yes | Next **CQ**. 1 to 10. A stored 0 becomes 1. Above 10 becomes 10 |
| Footer | `cannedCqFooter` | (empty) | Yes | Next **CQ**, once, after the repeated text |
| Send as | `cqFec` | (empty), which is **Normal** | No | Next **CQ** |
| Custom FEC for CQ | `cqFecCustom` | (empty), which is 100 baud twice | No | Next **CQ** sent as **Custom** |
| Custom FEC | `fecCustom` | (empty), which is 100 baud twice | No | Next **Send FEC** with **Custom**. Only in the FEC window, with **Change…** |

The page shows your CQ as it goes out. What belongs to it is in the window that **Edit CQ…** opens. The three FEC settings are kept for each modem.

## Appearance

{cols: 22,24,14,8,32}
| Setting | Key | Default | Ask? | Takes effect |
| --- | --- | --- | --- | --- |
| Text size | `textSize` | 13 | No | While you change it. **Cancel** puts the old one back. 8 to 28. For the transcript, Compose, and **Waiting to send** |
| Sent text | `outgoingText` | Gray `#808080` | No | At once, including text already on screen |
| Received text | `incomingText` | Black `#000000` | No | The same |
| Buddy name width | `buddyNameWidth` | 16 | No | At once. 5 to 40 characters of a buddy's name in **Stations** |
| Show frequency in | `frequencyUnit` | `kHz` | No | At once. `kHz` or `MHz`. Changes how the frequency is typed and shown |

## Not in the settings window

{cols: 22,24,14,8,32}
| Setting | Key | Default | Ask? | Where it comes from |
| --- | --- | --- | --- | --- |
| Frequency | `frequencyKhz` | `0`, not set | No | Main window. Saved about a second after it changes. Always in kHz |
| On-air status | `onAirStatus` | (empty) | No | Main window, **Enter**. Only shown with on-air reports |
| Station ID | `stationId` | (empty) | No | 8 random letters and digits, made once when on-air reports are turned on |
| Last logged power | `logPower` | (empty) | No | Saved after a contact is sent |
| Transcript folder | `transcriptFolder` | (empty) | No | The folder of the last **Save transcript** |
| Debug log | `debugLogEnabled` | Off | No | At once, from **Modem → Dev Tools → Debug settings…** |
| Buddies expanded | `buddiesExpanded` | On | No | Written when settings are saved. Remembered for the next start |
| Heard expanded | `heardExpanded` | On | No | Same |
| Mentioned expanded | `mentionedExpanded` | On | No | Same |
| Main window placement | `windowMain` | (not set) | No | Next start. Unset or off-screen uses 640 by 560. It can be as narrow as 240 |
| ARQ window placement | `windowArq` | (not set) | No | Unset uses 640 by 520. Minimum 580 by 440 |
| FEC window placement | `windowFec` | (not set) | No | Same defaults and minimums as the ARQ window |

**Settings → Reset window locations** clears the three placement keys, saves, and stacks open windows on the main window.

A click on the color after **Sent text** or **Received text** opens `Text color`, with the sample `RR 73 OM SK`. Any stored timestamp other than 0, 1, or 2 is treated as off.

## Not saved

| Control | Default when a window opens | Where it lives |
| --- | --- | --- |
| **Long path** | Off | Main window, this session |
| **FEC mode**, which button is selected | **Normal** | FEC window, this session |
| **Away** | Off | FEC window, this session |
| **Being called** | Empty, and the list starts expanded | Memory only |

# Screens and controls

The program is the main window plus a FEC window and an ARQ window. **Alt** with the underlined letter opens a menu, such as **Alt+M** for **Modem**. Titles end in the build tag, `0.0.124` or `dev`.

## Main window

The title is `PactorRATT_Alpha` plus the build tag.

| Control | What it shows or does |
| --- | --- |
| Top line | `Calling` and the callsign, with **Cancel**, while an outbound call is in progress. Then the callsign and `no answer` |
| **Stations** | The list described below |
| **Callsign** | The station to call. Its right-click menu puts it on your buddy list |
| **Long path** | Calls over the long path. This session only |
| **Call (ARQ)** | Calls the station. Disabled until the modem is connected, and while **Modem → XMIT Inhibit** is on |
| **Monitor (FEC)** | Opens, minimizes, or restores the FEC window. Disabled until the modem is connected |
| Frequency | The large number under the buttons, with the band and a menu of favorites. Described below |
| **On-air status** | A text of your own for on-air reports. Only there while those are on. See Report that you are on the air |
| Bottom line | `Modem offline`, `Modem connecting…`, `Modem connected`, or `XMIT Inhibit on`, then the mode, which is `Idle`, `Listen`, `FEC`, or `ARQ`, then your Pactor callsign as the modem has it. All three stay in sight in a narrow window. While the modem is offline there is a **Connect** button |

## Frequency

The large number is the radio's dial frequency, as you entered it. The program does not read or tune the radio, and it does not add an offset for the modem's audio tones here. Only an on-air report has the center of the signal. The row works the same with the modem offline. Before you enter a frequency it shows dashes.

| Action | Result |
| --- | --- |
| Click the number | It becomes a text box with the number selected |
| **Enter** | Sets the typed number. One that can't be used gets a red outline and a reason, and the box stays open |
| **Esc**, a click anywhere else, or switching windows | Discards what you typed and restores the previous frequency |
| Mouse wheel over a digit | Changes that digit at once, with no **Enter**. Digits dropped as trailing zeros show in gray while the pointer is over the number |
| The arrow button | Lists your favorites. Picking one sets it at once. **Add current frequency…** asks for an optional name. Adding a frequency already in the list renames it. **Remove** deletes one |

The unit is kHz or MHz, from **Show frequency in** in the settings, on the page **Appearance**. The decimal point is optional and must be a period. In MHz a second period is left out, so `14.088.37` is 14.08837. The range is 1000 to 500000 kHz, or 1 to 500 MHz, so a number typed in the wrong unit is always refused.

The band is the amateur band that holds the frequency, by the widest limits used anywhere. A dash means it is outside those bands. It is not a check of your license.

## Menus

| Menu | Item | Action |
| --- | --- | --- |
| **File** | **Exit** | Same path as closing the main window |
| **Settings** | **Modem…** | The settings, starting with the page **Modem** |
| **Settings** | **Program…** | The settings, starting with the page **Station** |
| **Settings** | **Reset window locations** | Clears saved bounds and restacks open windows |
| **Modem** | **Connect** | Opens the port and sets the modem up. Enabled when not connected and not busy |
| **Modem** | **Disconnect** | Puts the modem's settings back and leaves Host Mode. Enabled when connected or busy |
| **Modem** | **XMIT Inhibit** | Checkbox. Not on an SCS modem, which cannot do it. Checked sends Host `XON` (XMITOK OFF): the modem stops keying the radio's PTT line, and the bottom of the main window shows `XMIT Inhibit on`. Unchecked sends `XOY`. While checked, **Call (ARQ)**, **Send FEC**, and **CQ** are disabled, and a double-click on a station does not call. Enabled only when connected. Not saved. On connect the box is set from the modem's own XMITOK, which the PK-232 keeps across power cycles. If **Switch XMIT Inhibit off** is on, connect sends `XOY` first. Disconnect and exit leave XMITOK as it is. It blocks the PTT line, but the modem still makes sound, so a radio keyed by VOX would transmit |
| **Modem** | **Dev Tools** | The submenu in Dev Tools, later in this chapter. It opens on hover |
| **Help** | **Quick start**, **Operator manual**, **Stations on the air** | Pages in your web browser |
| **Help** | **About** | `About PactorRATT_Alpha` |

## Stations

The lists are **Buddies**, **Heard**, **Mentioned**, and, with a PK-232 or PK-900, **Being called**. One click on a station puts it in **Callsign**. A double-click calls it at once. Whether the first three are open or closed is saved. **Being called** starts open.

| List | What fills it |
| --- | --- |
| **Buddies** | `config\buddies.json`. A new file is `N0CALL` and `KJ7RBS` with no names. Remove any call you do not intend to use |
| **Heard** | Callsigns parsed from FEC lines. Cap 12, newest first. Your own callsign is skipped. Saved |
| **Mentioned** | Callsigns mentioned in those lines, same cap and same save |
| **Being called** | Stations that someone is calling. A PK-232 prints such a call as a line ending in `<C>`. This session only |

The parser that fills Heard and Mentioned accepts a token of one or two letters, one digit, and one to three letters. Your own callsigns are not checked against that pattern.

Buddy rows show the callsign, the name, and the note, each in a column of its own. **Buddy name width** in the settings, on the page **Appearance**, sets how much of the name shows. The note fills the rest of the line, so a wider window shows more of it. Text that is cut off ends in three dots, and hover shows all of it. An empty file shows `(no buddies yet)`. A file that cannot be read shows `(failed to read buddies.json)`, and is then not overwritten. Neither row starts a call.

| Right-click | Items |
| --- | --- |
| A buddy | **Call**, **Edit name and note…**, **Move to top**, **Remove from buddies** |
| A station in one of the other lists | **Call**, **Add to buddies…** or **Edit name and note…**, **Remove from this list** |
| The name **Buddies** | **Add buddy…** |
| The name of another list | **Clear this list** |
| The **Callsign** field | **Add to buddies…** or **Edit name and note…** |

**Add buddy** and **Edit buddy** ask for **Callsign**, **Name**, and **Note**, with **Save** and **Cancel**. Edit locks the callsign. A name and a note may be blank and may not contain `|` or a line break. A name is limited to 40 characters and a note to 200. The callsign is uppercased. Duplicate callsigns are dropped. A new call is inserted at the top. An existing call keeps its place and updates the name and note.

A buddies file whose text starts with `[` is read as a JSON list and rewritten as `CALLSIGN|Name|Note` lines. Version 0.0.120 and older don't know notes: they join a note to the name, and save it like that. An existing line file is not replaced with the default two calls.

In the transcript of the FEC window, double-click a callsign to copy it into **Callsign**. That copy does not start a call. Right-click **Populate callsign** copies the selection.

## FEC window

The title is `FEC — PactorRATT` plus the build tag. The minimum size is 580 by 440. The bar above the buttons can be dragged, for more text or more macro buttons.

| Region | What you do there |
| --- | --- |
| **Transcript** | Read only. Its right-click menu has **Populate callsign** for selected text, **Copy**, **Select all**, and **Clear**. Double-click a callsign to copy it |
| **Compose** | What you type. Its right-click menu has **Cut**, **Copy**, **Paste**, **Select all**, and **Clear** |
| Notice line | One sentence on what just happened, or a blank |
| **Controls** | The buttons below |
| **Macros** | One button for each macro, and **New…** |
| Bottom line | The link chip, the speed, and `Modem connected` or `Modem offline`. The speed is `100` or `200` on a PK-232, and with the Pactor level on the others, such as `P-II 400` or `P-III SL3`. A dash means that the modem has not said |

| Control | Action |
| --- | --- |
| **Send FEC** | Sends all of Compose: the FEC command, the text, then CTRL-D. Disabled while **Modem → XMIT Inhibit** is on, and while FEC is being sent |
| **CQ** | Sends your CQ, the way **Send as** says. Right-click edits both. Sending is disabled while **Modem → XMIT Inhibit** is on; right-click still edits |
| **Fast**, **Normal**, **200 baud**, or **Normal**, **Custom**, **Change…** | Which you get depends on the modem. See Daily operation. **Normal** starts selected |
| **Away** | While checked, the next new ARQ window has your away message ready to send |
| **Abort** | Two presses, and only while FEC is sending |
| **Save transcript** | Writes a file you choose |
| **Log QSO** | Opens the Log QSO window. Disabled while **Logging program** is **None** |

## ARQ window

The title is the other station, then ` — ARQ — PactorRATT` and the build tag. The transcript, the notice line, and **Macros** are as in the FEC window. These are different:

| Region | What you do there |
| --- | --- |
| **Waiting to send** | Text that waits for your turn. You do not type in it. **Edit** in its right-click menu moves it back into Compose, in front of what is there. **Clear** drops it |
| **Compose** | What you type. **Send** beside it sends all of it, or puts it in **Waiting to send** until it is your turn |
| Bottom line | `Sending (ISS)`, `Receiving (IRS)`, or `Checking…`, the link chip, the speed, your callsign, four arrows stepping toward the receiving station, the other station, and `Modem connected` or `Modem offline`. The arrows step faster at a higher speed |

| Box | Buttons |
| --- | --- |
| **Changeover** | **Change over now!**, **Change over when sent**, **Canned changeover** |
| **Disconnect and log** | **Disconnect when sent**, **Canned disconnect**, **Disconnect now**, **Save transcript**, **Log QSO** |
| **Emergency** | **Abort**, **Disconnect anyway**, **Seize link** |

What each button sends is in Daily operation, and in its tooltip: what it does, then the commands.

### TMail notice

Only for a PK-232 or PK-900. A new ARQ window asks the modem whether TMail, its own mailbox, is on. Connect does not turn TMail off.

| What you see | What a click does |
| --- | --- |
| A flashing **Disable mailbox** button beside Compose | Sends `TLN` to turn TMail off |
| **Mailbox unknown** | The query or the disable did not succeed. The control can still be clicked |
| **Mailbox disabled** | Shown for about 3 seconds after a successful disable, then hidden |

This is not a mailbox reader. The program does not list or send TMail messages.

## Macros

`config\macros.ini` is created at startup if it is missing. A new file is comments only, so there is only **New…** until you add a macro. The name of a group in the file is the name on its button. Button order is the file order.

**F1** to **F12** press the first twelve buttons in the window you are typing in. Hover shows which key a button has.

| Line in the group | Effect |
| --- | --- |
| No prefix | Appended to Compose. Not sent |
| Starts with `>` | Sent the same way as **Send**. In the FEC window it goes to Compose, like a line without it |
| Starts with `\` and a Host command | That command. On a PK-232 or PK-900 it is two characters, and the first space after them is removed. On an SCS modem `\#CWID 1` is a command from its main menu, and `\%O` one of Hostmode's own. A DXP38 takes none |
| Starts with `>>` or `\\` | Literal Compose text. One prefix character is removed |
| Blank line | A blank Compose line |

On a PK-232 or PK-900 `OP`, `MM`, and `AE` are refused, and any other two-character command that you put behind a backslash is sent. On an SCS modem, commands that would leave Hostmode or Pactor, or restart the modem, are refused. A command that is not acknowledged stops the rest of the macro. Do not put a Host command in a macro unless you know what it does to the modem and to the radio. The program does not block mode changes on that line.

**New…** makes a macro, and a right-click on a macro's button edits it. The fields are **Name** and **Lines**, with **Save** and **Cancel**, and **Delete** at the left, which asks first. A name cannot contain `[`, `]`, or a line break, and it cannot duplicate another name. A body line that looks like a `[group]` header is rejected.

While a macro runs, the notice line names the macro and the result, including `done`, `already running`, `session is not active`, `the modem is still connecting`, and `FEC is still being sent`.

## Link chip

The chip on the FEC and ARQ status rows is the modem's link state.

| Chip | What it is telling you |
| --- | --- |
| STANDBY | Standby, or no modem connected |
| LISTENING | An SCS modem is listening and hears no station. It moves like PHASING |
| PHASING | Phasing. A PK-232 also says this while it listens |
| CHO | Changeover |
| IDLE | Idle |
| TRAFFIC | Traffic |
| ERROR | Error |
| RQ | Request |
| SYNC | Sync |
| INACTIVE | This FEC window is not the live link indicator, because an ARQ link owns it |
| DEAD | This ARQ link has ended. Later status bytes are ignored |

**Preview ARQ window** cycles these chips and does not send anything. A real link does not use that preview.

## Dev Tools

**Modem → Dev Tools** is not part of normal operating. The items are **Debug settings…**, **Debug Monitor…**, the modem's own, **Preview ARQ window**, and **Preview FEC window**. A PK-232 has **Status Monitor…**, **UBIT 10…**, **PD bug check…**, **Display…**, and **Preview in-testing notify** of its own, and a PK-900 the first three of those. A modem marked `(untested)` has **Open modem log folder**.

| Item | The only operator fact you need |
| --- | --- |
| **Debug settings…** | **Debug log** takes effect from here. **Window dimensions** is an overlay and is not saved |
| **Debug Monitor…** | Shows everything that is sent and received. It can also send a command by hand, including Host commands that `init.ini` and macros refuse, and it does not wait for an answer. It is not an operating procedure |
| **Status Monitor…** | A decoded mode line for diagnosis |
| **UBIT 10…** | Connect already turns UBIT 10 on. This window can send `UB10 ON` or `UB10 OFF` itself. You do not need it to operate |
| **PD bug check…** | The check for new modem firmware, run by hand. This one does not turn **XMIT Inhibit** on, and it can transmit during a live link. A clear result replaces the saved one. The checkbox does not switch the radio port. Not a normal control. Do not use it on the air |
| **Display…** | A lamp picture for diagnosis. The tuning bar and analog DCD are not controlled here |
| **Open modem log folder** | The logs of a modem that nobody has tried yet, one for each connection |
| Preview windows | Layout only. The notice says they are not linked |

**PD bug check** is not a tune-up or a speed test. You rarely need it: the program runs the same check itself when it meets a firmware date it has not seen. Run it by hand after fitting a chip with changed firmware but the old date.

# Files next to the program

Everything the operator can lose sits in the jar's folder. A different jar folder is a different set of files.

## Beside the jar

| File | Role |
| --- | --- |
| `PactorRATT_Alpha.jar` | The program |
| `PactorRATT.lock` | Held for the life of the process. On Windows, released when the process ends, including a crash |
| `PactorRATT.status` | `build`, `ready`, and `waitingForUserInput`, for an outside launcher that is not in this tree. The program rewrites it. It does not delete it, and the GUI does not show it |
| `PactorRATT.status.tmp` | Used while the status file is replaced |

`ready=true` is written after the main window is shown, before listen-on-start and autoconnect. A failed status write does not exit the program.

## In the config folder

| File | Role |
| --- | --- |
| `settings.json` | The settings in the Settings chapter |
| `settings.bad.json` | A previous unreadable `settings.json`. Not live config |
| `modems\` | A folder for each modem you have used, such as `modems\PK-232`. See below |
| `config.ini` | From versions before 0.0.122. Its lines are copied once to the PK modem's `init.ini`, and it is not used after that |
| `macros.ini` | Macro buttons. Created as comments if missing. An existing file is not reset |
| `pk232-pd-check.txt` | What the check for new modem firmware found, one line for each firmware. Created by the first check. The PK-900 has `pd-check.txt` in its own folder |
| `buddies.json` | `CALLSIGN\|Name\|Note` lines. Created only if missing, as `N0CALL` and `KJ7RBS` |
| `frequencies.txt` | Favorite frequencies, as `14068.5\|Name` lines, always in kHz. Not created until you add one |
| `heard.json` | Up to 12 callsigns. Not created until a list is saved |
| `mentioned.json` | Same as heard |
| `debug-YYYYMMDD-HHMMSS.log` | Written only while the debug log is on. One new file per process. The newest 10 are kept. Older debug files are deleted at startup |
| `startup-error.log` | Replaces the previous one when a start fails before the window is ready. Not part of the debug-log cleanup |

Most of these files are written to a new file first, which then takes the place of the old one. So a crash in the middle of a save leaves the old file.

In the folder of a modem:

| File | Role |
| --- | --- |
| `init.ini` | Settings that PactorRATT uses instead of the modem's own, under `[INIT]`. For a PK-232 or PK-900 also Host commands of your own, under `[COMMANDS]`. Created if missing. An existing file is not reset |
| `settings-backup.1` to `settings-backup.5` | The modem's own settings at the last five connects, the newest first. Not for a DXP38 |
| `settings-backup-restore` | What has to go back to the modem. It is there only while the modem has something that is not its own. Do not delete it: after a crash the next connect needs it. Not for a DXP38 |
| `log-YYYYMMDD-HHMMSS.txt` | Only for a modem marked `(untested)`. Everything one connection sent and received. The newest 10 are kept |

A transcript is not in this list. It goes to the path you pick in **Save transcript**. The suggested names are in Daily operation.

`startup-error.log` begins with `PactorRATT couldn't start.` and includes the time, the build, the Java version, and a stack trace. The dialog points at that file.

## What a crash can lose

| Lost or at risk | What survives |
| --- | --- |
| Transcript, Compose, **Waiting to send**, **Long path**, the selected **FEC mode**, **Away**, and the list **Being called** | Nothing of those, unless you already used **Save transcript** |
| A change to the settings that was just being saved | The settings from before it. If `settings.json` cannot be read for another reason, the next start moves it to `settings.bad.json` and uses defaults |
| Host Mode and the transmitter state | Not cleaned up. The process is gone, so nothing stops the modem. Look at the radio |
| The modem's own settings | They are in `settings-backup-restore`. The next connect puts them back first |
| The check for new modem firmware, if it was running | The modem is left with **XMIT Inhibit** on. The next connect to it turns that off and runs the check again |
| Heard or Mentioned if that save failed | The previous file. The lists on screen had continued. The failure is a debug-log line only when the log is on |
| `init.ini` and `macros.ini` | Left as they were. They are not rebuilt over an existing file |
| Dead ARQ windows' text | Kept until you close them, in a normal run. A killed process loses them |

**Close older ARQ windows** closes leftover ARQ windows with no abort and no save. Save first if the text matters.

# When something goes wrong

Most failures show a dialog, or one sentence on the FEC or ARQ notice line. With the debug log off, a failure that did not get a dialog exists only as that sentence. Turn the log on before you repeat a failure you need to keep.

The log is `config\debug-YYYYMMDD-HHMMSS.log`. Lines are time-stamped. Host traffic is included while the log is on. Notices from the QSO windows are copied there too, and so is each contact sent to DXKeeper.

## How a failure shows up

On a PK-232, commands and chat blocks wait up to about two seconds for an acknowledgement. Text is never sent again automatically. Abort tries up to 10 times, reading a setting up to 3 times, and the Host Mode probe tries the `RESTART` path once.

The program asks the modem one thing at a time. A hung connect is not a second copy of the program trying to help. Wait for the dialog, or use **Modem → Disconnect** if the session is up and you need to stop.

A FEC send is watched until the modem reports that it is over. After five minutes a notice says that it is still going, which is normal for a long text. **Abort** in the FEC window stays enabled the whole time. **Modem → Disconnect** and **File → Exit** stop the modem too. If the radio is still transmitting after that, switch the modem off.

## Practical failures

| What you see | What it means | What to do |
| --- | --- | --- |
| `PactorRATT is already running from this folder.` | This home folder's lock is held. Exit code 10 | Use the copy that is already open, or exit it. A second folder is a different config |
| `PactorRATT couldn't start.` and `startup-error.log` | Start failed before the window was ready. Exit code 1 | Read the log. Typical causes are a folder that cannot be written |
| `settings.json couldn't be read`, and `settings.bad.json` appears | The settings file was not valid JSON | The run uses defaults. Repair the bad file only if you need something from it. Do not treat `settings.bad.json` as live |
| Check-settings dialog you did not expect | A prompted key was missing or not a legal value | Read the filled-in defaults, especially port and baud. **Save** keeps them. **Exit** quits |
| `PactorRATT — Your callsign` at a start | No **Pactor Callsign** is saved | Type it, then **Save**. If it comes up at every start, `settings.json` cannot be written |
| The settings open by themselves, on the page **Modem** | No COM port is picked yet | Pick your modem and its port. **Save** connects |
| `Failed to open COM port` or `COM port not found` | The modem's port isn't on this PC now, or another program already has it. A second copy in another folder can cause the second open to fail | Free the port. Connect once |
| `Could not enter Host Mode.` | A PK-232 or PK-900 did not answer the Host probe, including after one `RESTART` attempt | Power and cable, then 9600 8N1. Switch it off and on. Close Debug Monitor or Status Monitor if they are holding the port |
| `No answer from a` PTC, P4dragon, or DXP38 | Nothing answered on that port | Is it switched on, and is it the right port and modem? Switch it off and on, then connect |
| `Unsupported modem` | Another modem than the one that is picked, or firmware without Pactor. Nothing was changed | Pick the modem that the message names. Firmware without Pactor needs new chips |
| Compatibility warning, `You may continue at your own risk.` | The program does not know this firmware | **No** cancels before anything is changed. **Yes** goes on, on hardware the program does not claim |
| `Untested modem` | The driver was written from the manual, and nobody has tried it | **Yes** connects. Please send the log |
| `… can't be your Callsign` or `… can't be your Pactor Callsign` | The modem that is picked cannot take it. The message says what it takes | Change it under **Settings → Program…**, then connect again |
| `Callsign not set` | The modem did not take **Callsign** as its `MYCALL`, most likely because its `MYMAIL` is the same | Pactor works without it. Give it another SSID, or leave **Callsign** empty |
| `Pactor Callsign not set` | The modem did not take **Pactor Callsign**, and would send with the one it has | Do not transmit. Change it, then connect again |
| `Modem settings not used` | Lines of `init.ini` cannot be used, or the modem did not take a value | The connect goes on, and the modem keeps its own for those. Fix the lines, or choose again under **Edit modem settings…** |
| `Your command failed:` or `Host command failed:` | The modem refused a Host command | If it is yours, fix it under `[COMMANDS]` in `init.ini`. Then connect again |
| `The modem is not in Pactor standby.` | Listen was not turned on because the mode was neither standby nor listen | Disconnect and connect again, then open **Monitor (FEC)** |
| `The connection to the modem was lost` | The port is gone, for example because a USB cable was pulled, or the modem has stopped answering, for example because it was switched off. An ARQ window is marked dead with `ARQ ended — the connection to the modem was lost.` | Look at the radio. Check power and cable, then **Modem → Connect**. That also puts back the modem's settings |
| The top of the main window shows `no answer` | The modem gave up, or its usual time for that has passed. No abort was sent | Watch the radio. If it is still transmitting, **Modem → Disconnect** |
| `[Abort Failure]` and the link stays up | Ten abort tries did not leave ARQ or FEC | Try **Disconnect** in the dialog, or **Disconnect anyway** in the ARQ window. If you were exiting, the exit dialog stays. Do not kill the process while the radio may be keyed |
| `The modem may still be transmitting`, after a disconnect | The modem did not confirm that it stopped a call, a link or FEC before the program let it go | Look at the radio. If it is still transmitting, switch the modem off |
| `The modem may be transmitting` | A PK-232 or PK-900 is in a call, a link, or FEC that the program knows nothing of | Look at the radio. To stop it, use **Modem → Disconnect** |
| Exit dialog will not leave | Abort did not clear the link | Use **Disconnect** on that dialog and wait out the 30 seconds. Stay at the radio |
| Process was killed, or the computer lost power | Nothing stopped the modem or put its settings back. The transcript is gone. The lock is released on Windows when the process is gone. `PactorRATT.status` is left behind | Look at the radio, and switch the modem off if it is transmitting. Start the program again and use **Modem → Connect**, which puts the settings back, then **Modem → Disconnect** or **File → Exit** |
| A window is off the screen | Saved placement is on a monitor you no longer have | **Settings → Reset window locations** |
| `Settings not saved` | The settings file could not be written | Free disk space or permissions in the jar folder. An unreadable file that could not be set aside will not be overwritten |
| FEC text is back in Compose after **Send FEC** | The modem did not take it. Part of it may have gone out. The notice line says why | Press **Send FEC** again. If the notice says the modem may still be sending, press **Abort** first |
| You expected a file, BBS, or Winlink | Those are not this program | Use it as a keyboard chat terminal only |

`Modem connection failed` is the dialog title for a connect that stopped. `Modem connection lost` is the title when the port goes away or the modem stops answering while it is connected.

# Safety and limits

The startup dialog is the short form of this chapter. The limits below are the ones the program actually enforces, and the ones it leaves to you.

## What the program enforces

| Limit | How |
| --- | --- |
| One live ARQ link | **Call (ARQ)** is refused with `An ARQ link is already active.` |
| No `PN` or `Pt` during that live link | Listen will not change the modem mode while the link exists |
| One FEC send at a time | **Send FEC** and **CQ** are disabled until it is over. What you type meanwhile stays in Compose |
| FEC **Abort** only during a FEC send | Disabled the rest of the time, and not during live ARQ |
| Abort on the air buttons takes two presses | The exit and close dialogs are one click, and they run the same sequence |
| Empty FEC text is not sent | A blank CQ body and a blank footer send nothing |
| CQ repeat stays in 1 to 10 | Values outside that are pulled back |
| Changeover that would start while you are IRS | **Change over when sent** and **Change over now!** refuse, and the notice points you to **Seize link** |
| Firmware without Pactor, or another modem than the one picked | Connect stops before anything is changed |
| `OP`, `MM`, and `AE` under `[COMMANDS]` and in macros | Skipped or refused. A command that is refused stops the rest of that connect or that macro |
| The modem's own settings | Backed up at each connect, and put back at a disconnect, an exit, or the next connect. Not for a DXP38 |
| Changing the modem's connection settings while connected | The modem is disconnected |
| One process per folder | The second start exits with code 10 |
| **PD bug check** button | Stays disabled until its checkbox is ticked. The checkbox does not change the radio |

## What the program does not enforce

| Not checked | What you do instead |
| --- | --- |
| Frequency, band, power, duty cycle, license | You follow your license. The program never reads the radio |
| Unattended operation | After the warning, the program can connect and listen with no further click. An incoming connect opens ARQ with no extra confirm. Do not leave it |
| Whether a callsign is real, or yours | What you save as **Pactor Callsign** goes on the air, once you connect again |
| A live update of the callsign | **Save** writes the file. The modem gets it on the next **Modem → Connect** |
| A baud rate the modem cannot do | The dialog allows them all. Stay on the default unless you know the modem |
| Data bits, parity, and flow control other than the defaults | They can be saved. No modem in the list needs them |
| Killing the process | Nothing stops the modem then. Host Mode is left only by **File → Exit**, the main-window close box, or **Modem → Disconnect** |
| Two homes on one radio | The second open of the COM port fails. The first copy is still on the air |
| Debug Monitor commands | Any Host command can be sent, with no wait for the answer. Not an operating procedure |
| **PD bug check** during a QSO | It can transmit during a live ARQ or FEC send. Closing its window does not stop that transmission. Do not use it on the air |

## UBIT 10, TMail, and two copies

UBIT 10 is how a PK-232 or PK-900 reports its state to this program. Connect turns it on, and a disconnect or an exit puts it back to what the modem had. You do not need the **UBIT 10** dev-tools window for a normal QSO.

TMail may already be on in a PK-232 or PK-900. The program notices when an ARQ window opens. The flashing mailbox control sends `TLN`. That is the whole mailbox feature.

Two copies in two folders do not share `settings.json`, buddies, or the lock. They can still be pointed at one modem. Only one open of that COM port will succeed. Do not run two copies against one radio.

A chat you care about is saved only by **Save transcript**. A normal exit is **File → Exit**. The radio is yours to supervise until it is back on receive.

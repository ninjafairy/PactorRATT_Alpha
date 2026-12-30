---
title: PactorRATT Quickstart Guide
product: PactorRATT_Alpha
date: December 2026
audience: Licensed amateur operator, first session
stand_alone: Standalone first session. The operator manual is not required.
---

# Before you key the radio

PactorRATT is the terminal. The PK-232 is what keys the radio. You choose the frequency, you identify the station, and you stay at the radio while the program is connected.

:::warning The transmitter is live
The PK-232 keys the radio. Connecting changes settings stored in the TNC. Exit the program normally when you are done, and do not leave it unattended.

The startup dialog says the program will wipe all settings on the PK-232, and that it may leave the radio in transmit.

Connect writes your callsigns and a fixed set of Pactor and Host settings. It is not a full factory-reset command.
:::

![Operator to radio](assets/quickstart-signal-path.png)

You use PactorRATT. It talks to the PK-232 on the COM port. The PK-232 keys the radio.

# Install Java and start the jar

There is no installer. You need a Java 21 or newer runtime, so that the `java` command works, and a copy of `PactorRATT_Alpha.jar`. This guide does not name a Java vendor or a download page. Maven is for building from source. You do not need it to run the jar.

1. Install a Java 21 or newer runtime.
2. Put `PactorRATT_Alpha.jar` in a folder of its own. That folder is the program's home. A `config` folder is created beside the jar, not in whatever directory the terminal is using.
3. Connect the PK-232 to the computer, and connect the radio the way you already do.

Open a terminal and run the command below. Use the real path to your jar. Keep the quotes if the path contains spaces.

```
java --enable-native-access=ALL-UNNAMED -jar "C:\Radio\PactorRATT_Alpha.jar"
```

One folder runs one copy. If PactorRATT is already open from this folder, the message is **PactorRATT is already running from this folder.** Close that copy. A different folder is a separate setup.

# First connect

## The warning

The first window is **PactorRATT_Alpha — Warning**. Read it. The close box does nothing.

1. **Dont break my stuff** is the default. It exits. The TNC is not opened.
2. **Risk it for the Biscuit** continues.

## Your callsign

The first time, **PactorRATT — Your callsign** comes up next. PactorRATT does not start without it.

1. Type your callsign in **Callsign**. **Pactor Callsign** is filled in from it by itself. That is the one other stations see.
2. Click **OK**.

You can change both later under **Settings → Program…** The TNC gets them on the next **TNC → Connect**, not at the moment you click **Save**, and keeps them after you disconnect.

The **Callsign:** box on the main window is the station you want to call. It is not your own callsign.

## The COM port

The rest starts at its defaults: no COM port, 9600 8N1, and flow control NONE. Autoconnect is on, so the program tries **TNC → Connect** as soon as the main window opens. With no port saved, it stops and tells you to select a COM port under **Settings → Modem** before connecting.

The main window title is **PactorRATT_Alpha** and the version. A packaged jar shows **{{version}}**. If this run did not come from a jar, the same place shows **dev**.

Open **Settings → Modem…** The dialog is **Settings — Modem**. It already shows the PK-232, 9600 baud, 8 data bits, 1 stop bit, parity NONE, and flow control NONE. Choose the **COM port**. If the list is empty, type the port name. Click **Save**.

## Connect the TNC

**TNC → Connect** is the serial and Host session. **Begin ARQ** is an on-air call. Leave **Begin ARQ** until you mean to call someone.

1. Choose **TNC → Connect**.
2. Wait until the status reads **TNC: connected**.
3. Check **Pactor call:**. It should be your callsign.

The first time, a message titled **New TNC firmware** comes up before that. The program checks once how your TNC sends FEC. Transmitting is blocked during the check, but the TNC still makes sound, so if your radio is keyed by VOX, turn it off first. Click **OK** and wait up to 15 seconds.

The FEC window then opens on its own. Its title starts with **PtR FEC**. Listen on start is the default, so a successful connect opens that window. **FEC/Monitor** opens the same window if you need it again.

If **Pactor call:** is wrong, change **Pactor Callsign** under **Settings → Program…**, choose **TNC → Disconnect**, then **TNC → Connect** again. **TNC → Disconnect** leaves the program open.

:::note If the first connect stops
A second copy from this same folder shows **PactorRATT is already running from this folder.**

If the TNC is not one this program supports, a dialog titled **Unsupported TNC** appears and the connect stops.
:::

# FEC

Use FEC to monitor and to send one-way text, including a CQ. Nothing you type is on the air until **Send FEC** or **CQ**.

![FEC steps](assets/quickstart-fec-steps.png)

## Monitor, type, and send

Text the TNC hears appears in the **PtR FEC** window.

1. Click in **Compose** and type.
2. Press Enter. The default is **Line (Enter commits line)**. Enter commits everything currently in **Compose** into the App TX buffer and clears the box. **Send** commits that box the same way. Shift+Enter inserts a line break and does not commit.
3. Under **FEC mode**, leave **Normal**, or choose another. Most TNCs have **Fast** and **200 baud**. Some have **Custom** instead, and **Change…** beside it sets the speed and the repeats. **Normal** is selected when the window opens.
4. Click **Send FEC**. That sends the buffer the way you chose, and then ends the transmission.

If the buffer is empty, **Send FEC** does not transmit. Commit with Enter or **Send** first.

## Send a CQ

**CQ** does not send the Compose box. It sends the canned CQ text, repeated, and then the footer.

Right-click **CQ**. The editor is titled **CQ**. It has **Canned CQ text**, **CQ Footer**, **CQ Repeats**, and **Send CQ as**, which is the FEC mode for CQ only. Click **Save**. The first three are also in **Settings → Program…**, under **CQ text**: **CQ**, **Repeat**, and **Footer**.

If the canned CQ text and the footer are both empty, **CQ** sends nothing.

# People you call

**Stations** has four groups: **Buddies**, **Heard**, **Mentioned**, and **Connect**. Double-click a callsign to fill **Callsign:** and start **Begin ARQ**. That places an on-air call. Do it only when you mean to call.

## Buddies

The first time the buddies file is missing, the program writes two entries with blank names: **N0CALL** and **KJ7RBS**. Remove any call you do not intend to use. A double-click will call it.

Right-click a buddy:

1. **Add buddy** opens **Add buddy**. Type **Callsign:** and, if you want, **Name:** and **Note:**. Click **OK**.
2. **Edit name and note** opens **Edit buddy**. The callsign stays fixed. Change **Name:** or **Note:** and click **OK**.
3. **Move to top** puts that buddy first.
4. **Remove** deletes it.

Right-click the **Buddies** heading and choose **Add buddy** to add one that is not already in the list.

## Heard, Mentioned, and Connect

These lists fill while **PtR FEC** is monitoring.

- **Heard** is the station that sent the line: the word `de`, then the callsign.
- **Mentioned** is another callsign on that same line.
- **Connect** is a station being called: a connect beacon, a line of the form `>CALL <C>`. A call is added after the beacon repeats.

**Heard** and **Mentioned** are saved and come back next time. **Connect** is this session only.

Right-click a call under **Heard** or **Mentioned** for **Move to buddies** or **Clear**. Under **Connect** the choices are **Add buddy** and **Clear**. Right-click the group name and choose **Clear** to empty that list.

# An ARQ contact

**Begin ARQ** calls a station. The ARQ window opens when the link is connected, not when the call command is merely accepted. An incoming connect opens the same kind of window with no extra question.

![ARQ steps](assets/quickstart-arq-steps.png)

## Place a call

**Begin ARQ** stays off until the status reads **TNC: connected**.

1. Type the other station's callsign in **Callsign:**. This is not your own callsign.
2. Click **Begin ARQ**, or double-click a call under **Stations**.
3. A window titled **Calling** shows **Abort**. The status strip shows the call and **Cancel**. Either one cancels the call, and so does the **Calling** window's close box.
4. When the link connects, a window opens. The title starts with **PtR ARQ** and the other station's callsign.

If there is no answer, the strip shows the callsign and **no answer**.

**Longpath?** is optional. Check it before **Begin ARQ** for a long-path call. It lasts for this session only, and it does not change the text in **Callsign:**.

## When someone calls you

A station that connects to you opens the ARQ window immediately. There is no confirm dialog. The title starts with **PtR ARQ** and that station's callsign.

## IRS and ISS

The status line shows **IRS** or **ISS**.

On a new link it shows **checking** for a moment, until the TNC says which.

- **IRS** means you are receiving. Text you commit waits in **App TX buffer (IRS hold)** until you are **ISS**. The buttons in the **Changeover** and **Disconnect** boxes are off.
- **ISS** means you are sending. Enter or **Send** puts the committed text on the air.

## Changeover, disconnect, and abort

When you are **ISS** and it is time to turn the link over, use **Changeover**:

1. **Dump traffic & CHO NOW!**
2. **CHO after traffic**
3. **Canned CHO**

To end the contact while you are **ISS**, use **Disconnect**:

1. **Disc. when finished**
2. **Disconnect now**
3. **Canned text disc.**

**Abort**, in the **Emergency** box, takes two presses. The first press arms it. Press it again within about five seconds. In that same box, **Disconnect** stays available while you are **IRS**. Use it when the other disconnect buttons are off and you need the link down.

# Leave the link and exit

End the contact from the ARQ window. While you are **ISS**, use **Disc. when finished**, **Disconnect now**, or **Canned text disc.** While you are **IRS**, use **Abort** (press twice) or the **Disconnect** button in the **Emergency** box.

**TNC → Disconnect** closes the TNC session and leaves PactorRATT open. It is not the quit command.

To quit, use **File → Exit** or the main window's close box. If an ARQ link is still up, the dialog **Exit PactorRATT_Alpha** asks you to choose **Abort**, **Disconnect**, or **Cancel**. **Disconnect** counts down about 30 seconds, then aborts if the link is still up. **Cancel** returns you to the program.

A normal exit leaves Host Mode. Ending the process from outside the program does not.

:::warning On-screen text
Text on the screen is not written to a file when you quit.
:::

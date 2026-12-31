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
The PK-232 keys the radio. The program changes some of its settings while it is connected, and it may leave the radio in transmit. The first window you see says so too. Do not leave the station unattended.

Exit the program normally when you are done. Your PK-232 then gets its own settings back. Only your callsigns stay in it.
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

1. **Don't break my stuff** is the default. It exits, and nothing is sent to the modem.
2. **Risk it for the Biscuit** continues.

## Your callsign

The first time, **PactorRATT — Your callsign** comes up next. PactorRATT does not start without it.

1. Type your callsign in **Callsign**. **Pactor Callsign** is filled in from it by itself. That is the one other stations see.
2. Click **Save**.

You can change both later under **Settings → Program…** The modem gets them on the next **Modem → Connect**, not at the moment you click **Save**, and keeps them after you disconnect.

The **Callsign** box on the main window is the station you want to call. It is not your own callsign.

## The COM port

The main window opens, and then the settings, on the page **Modem**. They open by themselves because PactorRATT does not know your COM port yet. **Modem** at the top already says PK-232.

1. Choose the **COM port**. The list has the names that Windows gives the ports. If there is only one, it is already chosen. If yours is not in the list, choose **Show all ports** at the end of it.
2. Leave the rest as it is. 9600 baud, 8 data bits, 1 stop bit, no parity, and no flow control are right for most PK-232s.
3. Click **Save**. PactorRATT connects right away.

If you click **Cancel**, the modem stays offline. **Modem → Connect** brings the same page back.

The main window title is **PactorRATT_Alpha** and the version. A packaged jar shows **{{version}}**. If this run did not come from a jar, the same place shows **dev**.

## Connect the modem

**Modem → Connect** is the session with the modem. PactorRATT does it by itself at every start, once it knows the COM port. **Call (ARQ)** is an on-air call. Leave **Call (ARQ)** until you mean to call someone.

1. Choose **Modem → Connect**, or **Connect** at the bottom of the main window, if it is not connecting already.
2. Wait until the bottom of the main window reads **Modem connected**.
3. Check the callsign on that line. It should be yours.

The first time, a message titled **New modem firmware** comes up before that. The program checks once how your PK-232 sends FEC. Transmitting is blocked during the check, but the PK-232 still makes sound, so if your radio is keyed by VOX, turn it off first. Click **OK** and wait up to 15 seconds.

The FEC window then opens on its own. Its title starts with **FEC**. **Monitor (FEC)** opens the same window if you need it again.

If the callsign on that line is wrong, change **Pactor Callsign** under **Settings → Program…**, choose **Modem → Disconnect**, then **Modem → Connect** again. **Modem → Disconnect** leaves the program open.

:::note If the first connect stops
A second copy from this same folder shows **PactorRATT is already running from this folder.**

If the modem is not the one that is picked, a dialog titled **Unsupported modem** appears and the connect stops.
:::

# FEC

Use FEC to monitor and to send one-way text, including a CQ. Nothing you type is on the air until **Send FEC** or **CQ**.

![FEC steps](assets/quickstart-fec-steps.png)

## Monitor, type, and send

Text the modem hears appears in the FEC window.

1. Click in **Compose** and type. Enter starts a new line, and nothing is sent yet.
2. Under **FEC mode**, leave **Normal**, or choose another. Most PK-232s have **Fast** and **200 baud**. Some have **Custom** instead, and **Change…** beside it sets the speed and the repeats. **Normal** is selected when the window opens.
3. Click **Send FEC**. That sends everything in **Compose** the way you chose, and then ends the transmission.

If **Compose** is empty, **Send FEC** does not transmit.

## Send a CQ

**CQ** does not send the Compose box. It sends your CQ text, repeated, and then the footer.

Right-click **CQ** to write them. The editor is titled **CQ**. It has **CQ text**, **Repeat**, **Footer**, and **Send as**, which is the FEC mode for CQ only. **Preview** shows what goes out. Click **Save**. **Edit CQ…** opens the same editor. It is under **Settings → Program…**, on the page **Canned text**.

If the CQ text and the footer are both empty, **CQ** sends nothing.

# People you call

**Stations** has four lists: **Buddies**, **Heard**, **Mentioned**, and **Being called**. One click on a callsign puts it in **Callsign**. A double-click calls that station at once, on the air. Do it only when you mean to call.

## Buddies

The first time the buddies file is missing, the program writes two entries with blank names: **N0CALL** and **KJ7RBS**. Remove any call you do not intend to use. A double-click will call it.

Right-click a buddy:

1. **Call** calls that station, like a double-click.
2. **Edit name and note…** opens **Edit buddy**. The callsign stays fixed. Change **Name** or **Note** and click **Save**.
3. **Move to top** puts that buddy first.
4. **Remove from buddies** deletes it.

Right-click the word **Buddies** and choose **Add buddy…** to add one. Type **Callsign** and, if you want, **Name** and **Note**. Click **Save**.

## Heard, Mentioned, and Being called

These lists fill while the FEC window is monitoring.

- **Heard** is the station that sent the line: the word `de`, then the callsign.
- **Mentioned** is another callsign on that same line.
- **Being called** is a station that someone is calling: a connect beacon, a line of the form `>CALL <C>`. A call is added after the beacon repeats.

**Heard** and **Mentioned** are saved and come back next time. **Being called** is this session only.

Right-click a call for **Call**, **Add to buddies…**, or **Remove from this list**. Right-click the name of a list and choose **Clear this list** to empty it.

# An ARQ contact

**Call (ARQ)** calls a station. The ARQ window opens when the link is connected, not when the call command is merely accepted. An incoming connect opens the same kind of window with no extra question.

![ARQ steps](assets/quickstart-arq-steps.png)

## Place a call

**Call (ARQ)** stays off until the modem is connected.

1. Type the other station's callsign in **Callsign**, or click it under **Stations**. This is not your own callsign.
2. Click **Call (ARQ)**.
3. A window titled **Calling** shows **Abort**. The top of the main window shows the call and **Cancel**. Either one cancels the call, and so does the **Calling** window's close box.
4. When the link connects, a window opens. The title starts with the other station's callsign and **ARQ**.

If there is no answer, the top of the main window shows the callsign and **no answer**.

**Long path** is optional. Check it before **Call (ARQ)** for a long-path call. It lasts for this session only, and it does not change the text in **Callsign**.

## When someone calls you

A station that connects to you opens the ARQ window immediately. There is no confirm dialog. The title starts with that station's callsign and **ARQ**.

## IRS and ISS

The bottom of the ARQ window shows **Receiving (IRS)** or **Sending (ISS)**.

On a new link it shows **Checking…** for a moment, until the modem says which.

- **Receiving (IRS)** means it is the other station's turn. Enter or **Send** puts your text in **Waiting to send**, and it goes out when it is your turn. The buttons that change over or disconnect are off until then.
- **Sending (ISS)** means it is your turn. Enter or **Send** puts your text on the air.

## Changeover, disconnect, and abort

When you are sending and it is time to turn the link over, use a button in the **Changeover** box:

1. **Change over now!** drops what has not gone out yet.
2. **Change over when sent** lets it go out first.
3. **Canned changeover** adds your changeover text at the end.

To end the contact while you are sending, use one of these in the box **Disconnect and log**:

1. **Disconnect when sent** lets everything go out first.
2. **Disconnect now** drops what has not gone out yet.
3. **Canned disconnect** adds your goodbye text at the end.

**Abort**, in the **Emergency** box, takes two presses. The first press arms it. Press it again within about five seconds. In that same box, **Disconnect anyway** stays available while you are receiving. Use it when the other disconnect buttons are off and you need the link down.

# Leave the link and exit

End the contact from the ARQ window. While you are sending, use **Disconnect when sent**, **Disconnect now**, or **Canned disconnect**. While you are receiving, use **Abort** (press twice) or **Disconnect anyway**.

**Modem → Disconnect** closes the session with the modem and leaves PactorRATT open. It is not the quit command.

To quit, use **File → Exit** or the main window's close box. If an ARQ link is still up, the dialog **Exit PactorRATT_Alpha** asks you to choose **Disconnect**, **Abort**, or **Cancel**. **Disconnect** counts down about 30 seconds, then aborts if the link is still up. **Cancel** returns you to the program.

A normal exit leaves Host Mode. Ending the process from outside the program does not.

:::warning On-screen text
Text on the screen is not written to a file when you quit.
:::

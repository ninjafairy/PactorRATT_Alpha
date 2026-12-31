# Testing a modem nobody has tried yet

Some modem drivers in PactorRATT were written from the manual, because we don't have the modem. In the list they say **(untested)**. If you have one of these modems, a short test and the log it leaves are all we need to find what is wrong and fix it.

**For a PK-900** there is a PDF of this with pictures: [PactorRATT_Testing_PK-900.pdf](Manual/PactorRATT_Testing_PK-900.pdf).

You need: the modem, its cable, a Windows PC, and about 20 minutes. Nothing can harm the modem. PactorRATT gives it its own settings back when it disconnects. Only your callsigns stay in a PK-900. (A HAL DXP38 can't show its settings. It gets the standard ones, and has its own again after it was switched off and on.)

## Before you start

- **Disconnect the radio** for steps 1 to 8. Pull the audio and PTT plugs at the modem.
- Close every other program that uses the modem.
- At its first start, PactorRATT asks for your callsign and then opens the settings for your modem, which are step 1. If you use both radio ports of a PK-900, **Callsign** can be one for each, such as `N0AAA/N0AAA-1`.
- Leave **Show me on the list of stations on the air** off under **Settings → Program** until the test is over, so that you aren't on the public list.
- Know which COM port it is on. Windows shows it in Device Manager under **Ports (COM & LPT)**.

## Without a radio

1. **Settings → Modem…:** pick your modem, then its COM port. Leave the speed as it is, unless your modem is set to another one. **Save**.
2. **Modem → Connect**, unless it connects by itself. Answer **Yes** to the question. It can take 10 seconds.
3. Look at the bottom of the main window. It should say **Modem connected**, and your callsign. If a message says that a callsign isn't set, write it down. If the callsign is wrong, leave out steps 9 and 10. If it doesn't connect, write down the message and go to step 11.
4. Open the **Monitor (FEC)** window, wait a minute, and close it again.
5. **Settings → Modem…**, then **Edit modem settings…**. Do the values under **On the modem** look right? (A DXP38 doesn't have that column.) Close it without changing anything.
6. In the **Monitor (FEC)** window, type a few words and press **Send FEC**. Do the modem's lights show that it sends, and does it stop by itself?
7. SCS modems and the PK-900: **Modem → Dev Tools → Debug Monitor…**. Type `#TXDELAY 9` in its Command box and press **Send**. The modem gets its own value back when you disconnect. On a PK-900, type `AD` in the Command box and `9` in the Payload box instead.
8. **Modem → Disconnect**, then **Modem → Connect** once more.

## With a radio

9. Connect the radio, set the power low, and use a dummy load if you have one. Send a few words with **Send FEC** again. Does the radio transmit, and stop by itself?
10. If you can, call another Pactor station, chat a little, hand the link over both ways, and disconnect.

Follow the rules for your license, and identify your station.

## Send us the logs

11. **Modem → Dev Tools → Open modem log folder.** The files are called `log-`, then the date and time. There is one for each time you connected.
12. Send all of them to KJ7RBS@gmail.com. Say which modem and firmware you have, which step went wrong, and what you saw. For a PK-900, also what it was set to in the program before: "PK-232" worked for some.

**The logs have everything that was sent and received,** so your callsign, your chats and the modem's own connect text are in them. Open them in Notepad first, and don't send one that has something private in it.

If the program hangs or closes by itself, the log is still there. Send it too.

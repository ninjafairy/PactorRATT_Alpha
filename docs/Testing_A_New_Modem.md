# Testing a modem nobody has tried yet

Some modem drivers in PactorRATT were written from the manual, because we don't have the modem. In the list they say **(untested)**. If you have one of these modems, a short test and the log it leaves are all we need to find what is wrong and fix it.

You need: the modem, its cable, a Windows PC, and about 20 minutes. Nothing can harm the modem. PactorRATT gives it its own settings back when it disconnects.

## Before you start

- **Disconnect the radio** for steps 1 to 8. Pull the audio and PTT plugs at the modem.
- Close every other program that uses the modem.
- Know which COM port it is on. Windows shows it in Device Manager under **Ports (COM & LPT)**.

## Without a radio

1. **Settings → Modem:** pick your modem, then its COM port. Leave the speed as it is, unless your modem is set to another one. **Save**.
2. **TNC → Connect.** Answer **Yes** to the question. It can take 10 seconds.
3. Look at what it says. If it doesn't connect, write down the message and go to step 11.
4. Open the **FEC/Monitor** window, wait a minute, and close it again.
5. SCS modems only: **Settings → Modem → Edit modem settings…**. Do the values under **On the modem** look right? Close it without changing anything.
6. In the **FEC/Monitor** window, type a few words and press **Send FEC**. Do the modem's lights show that it sends, and does it stop by itself?
7. SCS modems only: **TNC → Dev Tools → Debug Monitor…**. Type `#TXDELAY 9` in its Command box and press **Send**. The modem gets its own value back when you disconnect.
8. **TNC → Disconnect**, then **TNC → Connect** once more.

## With a radio

9. Connect the radio, set the power low, and use a dummy load if you have one. Send a few words with **Send FEC** again. Does the radio transmit, and stop by itself?
10. If you can, call another Pactor station, chat a little, hand the link over both ways, and disconnect.

Follow the rules for your license, and identify your station.

## Send us the logs

11. **TNC → Dev Tools → Open modem log folder.** The files are called `log-`, then the date and time. There is one for each time you connected.
12. Send all of them to KJ7RBS@gmail.com. Say which modem and firmware you have, which step went wrong, and what you saw.

**The logs have everything that was sent and received,** so your callsign, your chats and the modem's own connect text are in them. Open them in Notepad first, and don't send one that has something private in it.

If the program hangs or closes by itself, the log is still there. Send it too.

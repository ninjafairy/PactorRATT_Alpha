# SCS PTC-IIpro

Written 2026-12-23 from SCS's manual for firmware 4.0. **Nobody has tried it on a real one yet.** Package `modem.ptc2pro`, ID `ptc2pro`, files in `config\modems\PTC-IIpro`. Numbers in brackets are sections of the PTC-IIpro manual.

## What it is, and what the driver does

An RS-232 modem for Pactor-I and II, and III with a license. It has a text display, a port that can tune the radio, and room for two Packet modules, so Packet can go on at the same time as Pactor.

Its Hostmode chapter is the PTC-II's but for a few words. So the driver talks to it the way the PTC-II's does: it reads all 63 settings at the prompt, sets what the user wants there, then goes into CRC-Hostmode and stays in it until disconnect. The PTC-II control map in [`Modem_Driver_API.md`](../Modem_Driver_API.md) is right for it too, except for this:

| Action | Sent |
|---|---|
| Disconnect from the TNC menu, program exit | `#DD` if it is sending, `%L 0` if it is listening, `JHOST0`. At the prompt, each setting that was changed is read, gets the modem's own value, and is read again. After a macro or Debug Monitor command that may have changed a setting, all 63 are read first |

The PTC-II's and PTC-IIe's drivers put the settings back before they leave Hostmode. This one looks first, because Hostmode says OK to everything: only the prompt shows whether a change made there worked. The log has a line for each, such as `After Hostmode, CMSG is 0, as it was set`.

## What is different from the PTC-IIe's driver, which it began as

| What | How | Manual |
|---|---|---|
| Model | The letter B. Any other SCS modem is named, or asked about | 6.107 |
| `TONES` | 0 to 5 are all in this manual, so the editor quotes only this one, and marks 4 as recommended. The driver sets 4 unless the user chose another, because Pactor-III needs 3, 4 or 5 | 6.97 |
| `REMOTE` | Can also be 2, which lets a linked station tune the radio. It is 0 while connected, and gets its 2 back | 6.82 |
| Commands the user writes | `OFF` switches the modem off, and `@F1` starts to receive FAX, which blocks Pactor. Both are refused in macros and the Debug Monitor. `@F0`, which ends FAX, isn't | 6.68, 10.4.21 |
| Settings editor | A change while connected counts from the next connect, where it is checked at the prompt. It can count at once when a log has shown that this modem changes its settings in Hostmode: `SHOWN_IN_HOSTMODE` in `Parameters` | |
| Packet | Goes on by itself. Text only ever goes to the Pactor channel, and what the others have to say is dropped. Hostmode has no `PR` and `PT`, because this modem never has to switch between the two | 9.4, 10.4 |
| Connecting | If no channel answers `%T`, the one that `PTCHN` names is taken for Pactor's. If `JHOST4` does nothing, what the init file changed goes back at once | 5.14 |
| No answer | The message says what `AUTOBAUD` on the display means: nothing has reached the modem yet | 3.2 |
| No answer to a command | The next is marked as new, because the modem may have carried out the one without an answer, and would take the next for a repeat | 10.9.4 |
| Restoring | What a crash left on the modem goes back even if the next connect is cancelled. `settings-backup-restore` is only there while something has to go back. `ptc2-restore.txt`, from the first build with a PTC-II driver, isn't read. What is in it is another modem's | |
| Manual text | From this modem's manual | 6 |

Compared, and the same in both manuals: the limits, choices and factory values of every other setting in the editor, the audio levels included (30 to 3000 mV), the FEC modes, long path calls, the status bytes and speed levels, and CRC-Hostmode. 9600 baud is the standard here too, though the manual recommends 19200 or more (10.9.7).

## Not certain until a real one is tried

"The other two" are a real PTC-II and a real PTC-IIe, with firmware 4.0 and 4.1r. The log is `log-….txt` in the modem's folder.

| Assumed | If that is wrong | In the log |
|---|---|---|
| **A main menu command works in Hostmode with `#` in front.** No manual mentions it. It works on the other two, and other programs use it | PactorRATT's settings don't take. FEC doesn't start, and says so. Cancel and Abort don't stop a call, which then ends by itself after `MAXERR` tries | `After Hostmode, CMSG is 1, but was set to 0`. After a typed `#TXDELAY 9`, the line `TXDELAY: …` near the end has another number |
| Its answers at the prompt look like the other two's | A setting that isn't understood is asked for three times, then left alone, and isn't in the backup | `… not understood, so asked again` |
| Only the Pactor channel answers `%T`, which is asked at connect | If none does, the driver takes the one that `PTCHN` names (5.14). If a Packet channel does too, a call could go out there, but the one of `PTCHN` is asked first | `Pactor is on channel …` isn't the number after `PTCHN:`, or `No channel answers %T …` |
| A call shows as status `8F`, which the manual doesn't mention | After 6 s the program says that the call failed, but the modem goes on calling until `MAXERR` tries | After `C` and the callsign: which byte follows `AA AA FE 07 03` |
| It says `CONNECTED to` and `DISCONNECTED fm` in Hostmode, in these words | No window opens for a link | `Link news: …`, or `Code …`, with other words |
| The callsign set for the Pactor channel stays after a link. The manual says that channel 0's is used after a disconnect (10.4.5), but the other two kept it through 20 links | The next call goes out with another callsign | `After Hostmode, MYCALL is …` |
| It says nothing about calls to others in Hostmode. The other two don't, so the Connect list is hidden | Only the list is missing | `CONNECT-FRAME` |
| FEC at Pactor-III needs a license. The manual only says so for links (6.47) | It could be offered without one | |
| Nothing from Packet comes in the middle of an answer at the prompt. With the Packet monitor on (9.7.22) or a Packet link, it can | The setting is asked for again. A number in the Packet text could be taken for its value, and end up in the backup | Packet text in the answer to a setting |
| Nobody needs its Packet side while PactorRATT is connected | A Packet station that calls it gets a link, but no answer. With `USers` 0 the modem's mailbox answers (9.7.41) | `Channel 1, code 3, … bytes left out` |
| It already has a callsign | One that never got one may give PactorRATT's to its Packet channels and mailbox too (6.63, 9.7.27). The driver can't see that or put it back | `SCSPTC` in the answer to `MYCALL` |
| Its scanner is off (13.15). The driver doesn't look at it | The modem goes on tuning the radio by itself | Nothing |
| `TNC` is 0 or 1. With 2, for some Packet programs, the prompt is `*` (6.96) | Connecting fails, and says that something else answered. `TNC 0` in a terminal program helps | `No prompt, but: *` |
| It finds the speed itself (`SERBAUD` is auto), and wasn't switched off with `OFF` | No answer. After `OFF`, the first try may only wake it | TX lines without RX |
| Its firmware is 4.0 or later | Settings that it doesn't have are left out | `ERROR` in the answer to a setting |
| Disconnecting takes less than the 6 s that the program waits when it closes. At 9600 baud it should be 1 to 3 s, but about 6 s after a typed command or a macro, because all settings are read then | The rest is put back at the next connect | The end is missing |
| With `STATUS` 2, channel 255 lists channel 254 after each change of the status (10.6.1). The other two do | It is asked every time, as without it. Nothing else changes | No `The modem says when its status changes` |
| `L` and `%T` count what waits in the modem and what is confirmed, as on a real PTC-II and PTC-IIe | After CHO and Seize at the same moment, the link can come straight back once more. Text is never thrown away, because the numbers have to fit first | `The other station took the link before it was handed over`, and who had the link after the next changeover |

A P4dragon in its PTC compatibility mode 2 may call itself a PTC-IIpro, and then gets this driver.

**Pactor-III** isn't in the table because the manual is clear: with a license but `TONES` at 0, as in a new modem, links stop at Pactor-II (6.97). The driver sets 4. Look at `TONES` first when someone says that Pactor-III doesn't work.

**Left out:** commands for the radio (`TRX`) from macros. They are refused, as in the other drivers, though this modem would take `TRX F 14079.0` without leaving Pactor (6.99).

## A first test for a volunteer

Steps 1 to 9 put nothing on the air, because no radio is connected.

1. Unplug the radio's cable from the modem, then switch the modem on.
2. Under **Settings → Modem…**, pick **SCS PTC-IIpro (untested)** and its COM port, and save.
3. **TNC → Connect**, and answer **Yes**. It should be connected within 10 seconds.
4. In **TNC → Dev Tools → Debug Monitor…**, type `#BRIGHTN 1` under **Command** and press **Send**. The modem's display should get dimmer at once. If it is dim already, type `#BRIGHTN 7`.
5. Send `#TXDELAY 9` the same way. Nothing shows, but the log will say whether it worked.
6. Click **FEC/Monitor**, type TEST in that window, and press **Send**, then **Send FEC**. The modem's **Send** light should come on for some seconds.
7. Put N0CALL in the **Callsign** box and press **Begin ARQ**. The display should show `CON>N0CALL`. After 10 seconds press **Abort**, and that should go away.
8. **TNC → Disconnect**. Within 10 seconds the display should get as bright as it was at first.
9. **TNC → Dev Tools → Open modem log folder**, and send the newest `log-….txt`, whether it all worked or not.
10. Only if it did: connect the radio, chat with someone who knows about the test, disconnect, and send that log too.

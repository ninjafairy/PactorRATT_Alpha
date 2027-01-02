# Bugs and quirks

Firmware notes are from the PK-232MBX image dated 5 March 1993 (product byte `$C2`). The listing is a reconstructed disassembly. Command names in ROM are stored with bit 7 set on the last character, and the Host mnemonic is the first two stored name bytes reversed.

## Text right after `PD` can lose characters

Seen once, 2026-12-22, on v7.2 (`98 08 10 C2`), in 12 FEC sends whose text was checked at the other end. The program sent `FEC Normal test` and the other station received `F Normal test`.

The first 8-character block arrived as `F Normal`, full and in order, so the `EC` was most likely gone before the TNC built the block, not lost on the way across. The Host data ack was a normal `$00`.

The program sends the text as soon as `PD` is acknowledged. In every recording, the text is still arriving, or has only just arrived, when the TNC reports its own change to FEC (`$50 3`, about 15 to 100 ms after the text starts). The likely cause is that the TNC misses serial characters while it changes modes. That is not proven.

**Fixed in the driver** (`Pk232ModemDriver.sendFec`): after `PD` it waits for that `$50 3`, and holds the session so that nothing else is sent before the text. No poll, and no command from another window.

Holding the session matters. With the wait alone, the `OP` poll that follows `$50 0` went out in the same few milliseconds. 3 of 80 polls were lost, each held the text back for its 2 s timeout, and by then the TNC was already sending idles. Two of those messages never arrived, and three arrived behind `____`.

Measured on two TNCs over an audio cable with `fec-repeat`, comparing each message with what the other station received:

| Driver | Damaged or lost |
|---|---|
| Text sent at once (up to 0.0.120) | 1 of 80 |
| Waiting, but polls still sent | 5 of 80 |
| Waiting with nothing else sent | 0 of 240 |

The `$50 3` normally comes 16 to 100 ms after `PD` is accepted. On v7.0a it took 1.06 s once and 1.04 s once in about 400 starts. The driver waits up to 3 s, then sends anyway. A TNC that isn't ready isn't transmitting yet, so waiting costs nothing.

The recording is in `src/test/resources/pk232-fec-lost-characters`.

## Host `PD` (PTSend) ignores the repeat count

The manual says `PD` `n,x` sets the baud (`n` = 1 for 100, 2 for 200) and how many times each packet is sent (`x` = 1–5). With no arguments the default is `1,2`. Host status `00` only means the command was accepted. It does not mean `n,x` were applied.

On the air, `PD1,5` matches `PD1,1`. A 145-byte CQ after `PD1,5` stayed in Traffic (`$34` → `$33`) for 19.1 s, one 100-baud pass. Five passes would be about 91 s, and the default two passes about 36 s. Bare `PD` (no arguments) runs as 100 baud, two repeats. Any arguments run as one repeat, using the first number for both baud and the repeat count. `PD2` is the one-argument case: 200 baud, and the default repeat of 2. Two 200-baud passes of 32 bytes are about 3.8 s, the same length as one 100-baud pass, so that trial does not separate baud from repeat count.

Host `PD` matches the dictionary name `DPTSend`. The handler is `$4DBB` in the low-EPROM `$8000` bank (CPU `$4000`). It stores the repeat count at RAM `$8E56`. While the TNC is not linked, argument helper `$5480` points the parser at `$8CB8` on every call. That byte is the first character after the two Host letters, so for `PD1,5` it is `1`. The baud read consumes `1`. The repeat read calls `$5480` again, which puts the pointer back on that same `1`, and the parser stores `1`. Verbose `PTS 1 5` uses the forward path of `$5480` and can read both numbers.

The Pactor sender’s only read of `$8E56` is at `$4B44` in the high-EPROM `$4000` bank. When the live countdown `$8AD9` hits zero, that instruction copies `$8E56` back into `$8AD9`. Entering the transmit phase forces `$8AD9` to `1` at `$4AD5`.

`PK` and `MM` refuse writes below `$8000`, and `$5480` is ROM with no RAM vector, so Host software cannot patch the parser. Writing the spinner value to `$8E56` and `$8AD9` from the PD start lab, including immediately before `PD` and again as soon as its ack returned, did not change key-down time. The airtime still followed bare `PD` as two repeats and any arguments as one. Correcting `x` for every Host program takes a ROM change.

**What the program does about it.** It checks each new firmware fingerprint once, at connect (`Pk232ModemDriver.learnFec`): `PD1,3` and 32 random characters, timed from Traffic to Idle, with XMITOK and compression off. 3.5 to 4.5 s is the bug, 11 to 13 s is not. On v7.0a and v7.2 it took 4.02 to 4.03 s, the same with XMITOK on and off. The result is kept in `config/pk232-pd-check.txt`. With the bug, only `PD`, `PD1,1` and `PD2,2` are offered, because an equal pair does what it says. Patched firmware with a date of its own gets a check of its own, and then every `PD n,x`. Patched firmware that kept the old date shares the fingerprint, and so the saved result, of the unpatched one. The PD bug check in Dev Tools replaces that result. Either way round a wrong result does little harm: Custom is missing, or its messages go out once instead of `x` times.

## A called station loses text when the other one takes the link

**Won't be fixed by itself** (decided 2027-01-01). It gets covered by the planned "as sent" coloring of the transcript.

**What happens:** the other station presses **Seize link**, and a PK-232 that was called loses the text that was about to go out. Up to 79 characters were missing in the tests, and short text is lost completely. What waits behind it still goes out at the next turn. A PK-232 that made the call keeps all of it.

**Nobody is told.** The window shows the text as sent, and the other station sees a gap, or nothing.

**Seen on** both firmwares, 7.0a and 7.2, in 19 of 19 tries on 2027-01-01 over an audio cable. The station that had called kept its text in 16 of 16. PactorRATT sent no `TC`. [The tests](Live_Test_Plan.md#pk-232-with-pk-232-2027-01-01) have the details.

**Only when the link is taken.** Ordinary changeovers lost nothing. `AG` (`ACHG`) is sent by the station that takes the link, not by the one that loses text. PactorRATT sends it for **Seize link**, and when the receiving station disconnects, where the rest of the text is lost anyway. On the link it is a break-in, so a PTC with `%I` causes the same: in the night to 2027-01-02, a called PK-232 lost text in 3 of 3 tries against a PTC-II. Once it was only the last two characters. The PTC-II itself never lost any, called or calling, and a PK-232 that had called the PTC-II kept its text too ([the tests](Live_Test_Plan.md#pk-232-with-ptc-ii-2027-01-01)). So with a PTC at the other end, only the called PK-232 has this.

**Likely cause, not proven:** the TNC has already moved that text from its buffer to the next block. A caller keeps the block, a called station throws it away.

**What the coloring has to do about it:**

| Modem | What reports sent text | Enough by itself? |
|---|---|---|
| PK-232 | `EAS` on. [The Pactor chapter](Pactor_Chapter.md#echoing-transmitted-characters-as-sent-eas) says that it echoes characters the first time they are sent, not when they are confirmed. On two TNCs the echo came about a second before the other station had the text | **Probably not.** The lost text may be echoed too, and would then get the color of sent text. So when the link is taken from a called station, the last echoed text has to count as not confirmed. Not tried: run `clash` with `EAS` on first |
| PTC | `%M1` after the start of Hostmode. The "delayed echo" comes with code byte 8, once the other station has confirmed the text (SCS manual 4.0, 10.4.32) | Yes, by the manual. Not tried on a modem. `%T` gives only the number of confirmed characters |

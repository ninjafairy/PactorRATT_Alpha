package com.pactorratt.alpha.modem.dxp38;

import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.Feature;
import com.pactorratt.alpha.modem.ModemAction;
import com.pactorratt.alpha.modem.OptionValues;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The parts of the driver that need no modem. The bytes are those of the examples in HAL's document E2005. */
class Dxp38PartsTest {

    private static byte[] bytes(String hex) {
        return HexFormat.ofDelimiter(" ").parseHex(hex);
    }

    private static String hex(byte[] bytes) {
        return HexFormat.ofDelimiter(" ").withUpperCase().formatHex(bytes);
    }

    // ---- to the modem

    @Test
    void commandsAreAlwaysWhole() {
        // 4.1, 4.7 and 4.8.
        assertEquals("80 13 80 4B 80 39 80 43 80 57 80 00", hex(Command.MYCALL.bytes("K9CW")));
        assertEquals("80 19 80 4B 80 39 80 47 80 57 80 54 80 00", hex(Command.CALL.bytes("K9GWT")));
        assertEquals("80 1C 80 00", hex(Command.FEC.bytes()));
        assertEquals("80 07", hex(Command.DISCONNECT.bytes()));
        assertEquals("80 F6 80 00", hex(Command.FEC_SPEED.bytes(0)));
        // 3.4: mark, then space, each with the high byte first.
        assertEquals("80 EC 80 08 80 34 80 08 80 FC", hex(Command.TONES.bytes(2100, 2300)));
        assertThrows(IllegalArgumentException.class, () -> Command.TONES.bytes(2100));
        assertThrows(IllegalArgumentException.class, () -> Command.TONES.bytes(299, 2300));
        assertThrows(IllegalArgumentException.class, () -> Command.FILTER.bytes(2100, 2300));
        assertEquals("$801A", Command.CALL_LONG_PATH.toString());
        // Half of one would make the modem take the next command for the other half.
        assertThrows(IllegalArgumentException.class, Command.MYCALL::bytes);
        assertThrows(IllegalArgumentException.class, () -> Command.MYCALL.bytes(""));
        assertThrows(IllegalArgumentException.class, Command.FEC_SPEED::bytes);
        assertThrows(IllegalArgumentException.class, () -> Command.ABORT.bytes(0));
        assertThrows(IllegalArgumentException.class, () -> Command.FEC.bytes(0));
        assertThrows(IllegalArgumentException.class, () -> Command.FEC_SPEED.bytes(256));
    }

    /** Resets, the file loader, the EEPROM, the port's speed, AT commands, and what transmits in another mode. */
    @Test
    void whatMustNeverBeSentIsNoCommand() {
        Set<Integer> never = Set.of(0x00, 0x01, 0x03, 0x04, 0x08, 0x09, 0x0A, 0x0B, 0x0D, 0x0F, 0x10, 0x11, 0x12, 0x14,
                0x15, 0x16, 0x17, 0x18, 0x1D, 0x1F, 0x34, 0x69, 0x6A, 0x6B, 0x6C, 0x6D, 0x6F, 0x80, 0x81, 0x82, 0x85,
                0x86, 0x8B, 0x8C, 0x8D, 0x8E, 0x8F, 0x96);
        for (Command command : Command.values()) {
            assertFalse(never.contains(command.code), command.name());
        }
        assertEquals(Command.values().length, Arrays.stream(Command.values()).map(c -> c.code).distinct().count());
    }

    @Test
    void eachLineEndsWithACr() {
        assertEquals("one\rtwo\rthree\r", text(TextFeeder.characters("one\ntwo\r\nthree")));
        assertEquals("one\r\r", text(TextFeeder.characters("one\r\n\r\n")));
        assertEquals(0, TextFeeder.characters("").length);
        // One byte each. What has none becomes a question mark.
        assertArrayEquals(bytes("E9 FC 80 3F 0D"), TextFeeder.characters("\u00e9\u00fc\u0080\u2013"));
    }

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }

    // ---- from the modem

    /** Such as {@code 7A:0E} for {@code $807A $800E}, {@code 2B:"K9GWT"}, {@code "text"} and {@code own "text"}. */
    private static String shown(Report report) {
        if (report.code() >= Report.TEXT) {
            return (report.code() == Report.OWN_TEXT ? "own " : "") + '"' + report.with() + '"';
        }
        String with = report.with();
        boolean letters = with.length() > 2 && with.chars().allMatch(c -> c >= 0x20 && c <= 0x5F);
        return String.format("%02X", report.code()) + (with.isEmpty() ? "" : letters ? ":\"" + with + '"'
                : ":" + hex(with.getBytes(StandardCharsets.ISO_8859_1)));
    }

    private static List<String> read(ReportReader reader, String... pieces) {
        List<Report> reports = new ArrayList<>();
        for (String piece : pieces) {
            reader.read(bytes(piece), bytes(piece).length, reports::add);
        }
        return reports.stream().filter(r -> r.code() != Report.END).map(Dxp38PartsTest::shown).toList();
    }

    private static List<String> read(String... pieces) {
        return read(new ReportReader(code -> ""), pieces);
    }

    /** 4.7, the calling end, from the acknowledgment on. The two letters in the middle are the other station's. */
    private static final String CALL =
            "80 19 80 2B 80 4B 80 39 80 47 80 57 80 54 80 00 80 7A 80 0E 80 7A 80 0F 42 59 80 23 80 00";

    @Test
    void theExampleOfACall() {
        assertEquals(List.of("19", "2B:\"K9GWT\"", "7A:0E", "7A:0F", "\"BY\"", "23"), read(CALL));
    }

    /** Pieces arrive split anywhere. */
    @Test
    void itDoesNotMatterHowTheBytesArrive() {
        String[] bytes = CALL.split(" ");
        List<String> whole = read(CALL);
        for (int at = 1; at < bytes.length; at++) {
            List<String> split = read(String.join(" ", Arrays.copyOf(bytes, at)),
                    String.join(" ", Arrays.copyOfRange(bytes, at, bytes.length)));
            assertEquals(String.join("", whole), String.join("", split).replace("\"B\"\"Y\"", "\"BY\""),
                    "split at " + at);
        }
        assertEquals(String.join("", whole), String.join("", read(bytes)).replace("\"B\"\"Y\"", "\"BY\""));
    }

    /** 2.3, the other way round. */
    @Test
    void escapedText() {
        assertEquals(List.of("\"A\u0080B\u0081C\""), read("41 81 80 42 81 81 43"));
        assertEquals(List.of("\"\u0080\""), read("81", "80"));
        // An escape works for any character.
        assertEquals(List.of("\"A\""), read("81 41"));
    }

    /** $8030 to $8039 are digits there, and $8042 is a B, not a command that was repeated. */
    @Test
    void aCallsignIsNotReadAsCommands() {
        assertEquals(List.of("2B:\"N0BBB/1\"", "\"x\""),
                read("80 2B 80 4E 80 30 80 42 80 42 80 42 80 2F 80 31 80 00 78"));
        // The longest there is.
        assertEquals(List.of("2B:\"N0BBB/12\"", "7A:0E"),
                read("80 2B 80 4E 80 30 80 42 80 42 80 42 80 2F 80 31 80 32 80 00 80 7A 80 0E"));
        // Without one.
        assertEquals(List.of("2B", "7A:0F"), read("80 2B 80 00 80 7A 80 0F"));
    }

    @Test
    void whatBelongsToEachReport() {
        assertEquals(List.of("02:0A", "7B:38 00", "77:05 01", "A0:80 81", "7D:20", "7F:58 30", "2D:04", "2E:05", "24",
                        "29"),
                read("80 02 80 0A 80 7B 80 38 80 00 80 77 80 05 80 01 80 A0 80 80 80 81 80 7D 80 20 80 7F 80 58 80 30 "
                        + "80 2D 80 04 80 00 80 2E 80 05 80 00 80 24 80 00 80 29 80 00"));
    }

    /** 3.7. Whoever gets this wrong shows the user their own text as the other station's. */
    @Test
    void theStreamSwitchTellsOwnTextFromReceived() {
        assertEquals(List.of("30", "\"one\"", "31", "own \"two\"", "30", "\"three\""),
                read("80 30 6F 6E 65 80 31 74 77 6F 80 30 74 68 72 65 65"));
        // Also when it comes alone, long before the text.
        ReportReader reader = new ReportReader(code -> "");
        read(reader, "80 31");
        assertEquals(List.of("own \"a\"", "7A:00", "own \"b\""), read(reader, "61", "80 7A 80 00 62"));
        // From these on only the other station can be sending, so its text isn't lost if the switch back is.
        for (String report : List.of("80 7A 80 0F", "80 7A 80 0D", "80 7A 80 0C", "80 2B 80 4E 80 30 80 42 80 00")) {
            reader = new ReportReader(code -> "");
            read(reader, "80 31");
            assertEquals("\"b\"", read(reader, report + " 62").getLast(), report);
        }
    }

    @Test
    void aLostByteCostsLittle() {
        // A $80 in a callsign, and in front of a value.
        assertEquals(List.of("2B:\"N0BBB\"", "7A:0E"), read("80 2B 80 4E 30 80 42 80 42 80 42 80 00 80 7A 80 0E"));
        assertEquals(List.of("7A:0E", "\"x\""), read("80 7A 0E 78"));
        // The second half of a word.
        assertEquals(List.of("7A:0E"), read("80 80 7A 80 0E"));
        assertEquals("7A:0E", read("80 2B 80 4E 80 30 80 80 42 80 42 80 00 80 7A 80 0E").getLast());
        // The end of a callsign: what follows can't be part of it.
        assertEquals(List.of("2B:\"N0BBB\"", "7A:0E"), read("80 2B 80 4E 80 30 80 42 80 42 80 42 80 7A 80 0E"));
        assertEquals(List.of("2B:\"N0BBB\"", "\"hi\""), read("80 2B 80 4E 80 30 80 42 80 42 80 42 68 69"));
        // Half of it: one letter of the text goes with it, and no more.
        assertEquals(List.of("2B:\"N0BBB\"", "68", "\"i\""), read("80 2B 80 4E 80 30 80 42 80 42 80 42 80 68 69"));
        // A report that never gets its end is given up, but a callsign counts as far as it came.
        ReportReader reader = new ReportReader(code -> "");
        List<Report> reports = new ArrayList<>();
        reader.read(bytes("80 7F 80 58"), 4, reports::add);
        assertFalse(reader.idle());
        reader.giveUp(reports::add);
        assertTrue(reader.idle());
        reader.read(bytes("80 2B 80 4E 80 30 80 42"), 8, reports::add);
        reader.giveUp(reports::add);
        assertEquals(List.of("2B:\"N0B\""), reports.stream().map(Dxp38PartsTest::shown).toList());
        assertEquals(List.of("7A:0E"), read(reader, "80 7A 80 0E"));
    }

    /** The value or callsign may come back with the command (3). Without that knowledge, each of these went wrong. */
    @Test
    void aConfirmationWithWhatWasSent() {
        // $8002 is a unit status, $8005 a command, $8031 "own text follows" and $8030 "received text follows".
        assertEquals(List.of("EB", "F5", "7A:0E"), readAfter("\u0002", "80 EB 80 02 80 F5 80 7A 80 0E"));
        assertEquals(List.of("F7", "1C"), readAfter("\u0005", "80 F7 80 05 80 1C"));
        // $8008 is the confirmation of a reset, and it is in there twice.
        assertEquals(List.of("EC", "13"), readAfter("\b4\b\u00fc", "80 EC 80 08 80 34 80 08 80 FC 80 13"));
        assertEquals(List.of("EC", "13"), readAfter("\b4\b\u00fc", "80 EC 80 13"));
        assertEquals(List.of("19", "2B:\"N1BBB\"", "\"x\""), readAfter("N1BBB\0",
                "80 19 80 4E 80 31 80 42 80 42 80 42 80 00 80 2B 80 4E 80 31 80 42 80 42 80 42 80 00 78"));
        assertEquals(List.of("13", "\"x\""), readAfter("N0AA1\0", "80 13 80 4E 80 30 80 41 80 41 80 31 80 00 78"));
        // Without the end, and without anything, as in the example.
        assertEquals(List.of("13", "\"x\""), readAfter("N0AA1\0", "80 13 80 4E 80 30 80 41 80 41 80 31 78"));
        assertEquals(List.of("EB", "F5"), readAfter("\u0002", "80 EB 80 F5"));
        assertEquals(List.of("19", "7A:04", "2B:\"K9G\""),
                readAfter("K9G\0", "80 19 80 7A 80 04 80 2B 80 4B 80 39 80 47 80 00"));
        assertEquals(List.of("1C", "7A:14"), readAfter("\0", "80 1C 80 00 80 7A 80 14"));
    }

    /** What only looks like it is a report. */
    @Test
    void aConfirmationIsNotTooGreedy() {
        // A callsign with a 1 in front, and the stream switch right after the confirmation.
        assertEquals(List.of("19", "31", "own \"x\"", "30", "\"y\""), readAfter("1A0\0", "80 19 80 31 78 80 30 79"));
        assertEquals(List.of("19", "31", "7A:0E"), readAfter("1A0\0", "80 19 80 31 80 7A 80 0E"));
        // The same value a second time is an answer.
        assertEquals(List.of("EB", "02:0A"), readAfter("\u0002", "80 EB 80 02 80 02 80 0A"));
        // And so is one that comes later.
        ReportReader reader = new ReportReader(code -> code == 0xEB ? "\u0002" : "");
        assertEquals(List.of("EB"), read(reader, "80 EB"));
        reader.giveUp(report -> {
        });
        assertEquals(List.of("02:0A"), read(reader, "80 02 80 0A"));
        // Nor does it matter how it arrives.
        reader = new ReportReader(code -> code == 0xEB ? "\u0002" : "");
        assertEquals(List.of("EB", "F5"), read(reader, "80", "EB", "80", "02", "80", "F5"));
    }

    /** @param with what was sent behind the first command that is confirmed */
    private static List<String> readAfter(String with, String hex) {
        int command = bytes(hex)[1] & 0xFF;
        return read(new ReportReader(code -> code == command ? with : ""), hex);
    }

    // ---- commands typed in the Debug Monitor

    private static List<String> typed(String typed) throws IOException {
        return TypedCommand.read(typed, true).stream().map(Dxp38PartsTest::hex).toList();
    }

    @Test
    void typedCommands() throws Exception {
        assertEquals(List.of("80 A0"), typed("80A0"));
        assertEquals(List.of("80 A0", "80 77"), typed("  80a0  $8077 "));
        assertEquals(List.of("80 F6 80 01", "80 06"), typed("80F6 8001 8006"));
        assertEquals(List.of("80 13 80 4E 80 30 80 41 80 00", "80 83"), typed("8013 804E 8030 8041 8000 8083"));
    }

    @Test
    void typedCommandsThatCouldDoHarmAreRefused() {
        for (String refused : List.of("8000", "8001", "8008", "8009", "800F", "8096 8001 8080 8000 8000", "806A 8007",
                "8069 8007", "806F 8001", "806C 8002", "8003", "8004", "800A", "800B", "800D", "8010 8041 8000",
                "8012 8000",
                "8014 8000", "801D 8000", "8080", "8081", "8082", "8085", "808B", "808F", "8034", "8055",
                "8019 804E 8000", "801A 804E 8000", "801C 8000",
                // Not whole, or not a command.
                "80F6", "80EC 8008 8034 8008 80FC", "8013", "8013 8000", "8013 804E", "8013 804E 8007",
                "8013 8041 8041 8041 8041 8041 8041 8041 8041 8041 8000",
                "80F6 80F6 8009", "", "A0", "80 A0", "0041", "hello", "807A")) {
            String said = assertThrows(IOException.class, () -> typed(refused), refused).getMessage();
            assertFalse(said.isBlank(), refused);
        }
        // Also behind one that is fine.
        assertThrows(IOException.class, () -> typed("80A0 8009"));
    }

    /** A modem in its file loader would take any $8000 for the order to erase its firmware. */
    @Test
    void beforeTheModemHasAnsweredOnlySingleWordsGoOut() throws Exception {
        assertEquals(1, TypedCommand.read("8002", false).size());
        assertEquals(1, TypedCommand.read("807B", false).size());
        assertThrows(IOException.class, () -> TypedCommand.read("80F6 8000", false));
        assertThrows(IOException.class, () -> TypedCommand.read("8013 804E 8000", false));
    }

    // ---- the Debug Monitor

    private static List<String> monitor(Traffic traffic, boolean transmit, String... pieces) {
        List<String> lines = new ArrayList<>();
        for (String piece : pieces) {
            traffic.read(transmit, bytes(piece)).forEach(line -> lines.add(hex(line)));
        }
        return lines;
    }

    @Test
    void oneLineForEachThingInTheDebugMonitor() {
        Traffic traffic = new Traffic();
        assertEquals(List.of("80 13 80 4E 80 00"), monitor(traffic, true, "80 13 80 4E 80 00"));
        // Text goes out in pieces, but is shown by the line.
        assertEquals(List.of("48 65 6C 6C 6F 0D", "80 0C"), monitor(traffic, true, "48 65 6C", "6C 6F 0D", "80 0C"));
        assertEquals(List.of("48 69", "80 0C"), monitor(traffic, true, "48 69", "80 0C"));

        assertEquals(List.of("80 19", "80 2B 80 4B 80 39 80 00", "80 7A 80 0F", "42 59", "80 23 80 00"),
                monitor(traffic, false, "80 19 80", "2B 80 4B 80 39 80 00 80 7A 80", "0F 42",
                        "59 80 23 80 00 80 7A 80 0D"));
        assertEquals(List.of("80 7A 80 0D"), traffic.quiet().stream().map(Dxp38PartsTest::hex).toList());
        // Half of something is shown too, once nothing more comes.
        assertEquals(List.of(), monitor(traffic, false, "80 7F 80"));
        assertEquals(List.of("80 7F 80"), traffic.quiet().stream().map(Dxp38PartsTest::hex).toList());
        assertEquals(List.of(), traffic.quiet());
    }

    @Test
    void aConfirmationWithItsValueIsOneLine() {
        Traffic traffic = new Traffic();
        monitor(traffic, true, "80 EB 80 02", "80 F5 80 50");
        assertEquals(List.of("80 EB 80 02"), monitor(traffic, false, "80 EB 80 02 80 F5 80 50"));
        assertEquals(List.of("80 F5 80 50"), traffic.quiet().stream().map(Dxp38PartsTest::hex).toList());
    }

    @Test
    void questionsAboutTheLightsAreClutter() {
        Traffic traffic = new Traffic();
        assertEquals(List.of(), monitor(traffic, true, "80 7D"));
        assertEquals(List.of(), monitor(traffic, false, "80 7D 80 20"));
        // The first answer, and each new one.
        assertEquals(List.of("80 7D 80 20"), traffic.quiet().stream().map(Dxp38PartsTest::hex).toList());
        monitor(traffic, false, "80 7D 80 20", "80 7D 80 20");
        assertEquals(List.of(), traffic.quiet());
        monitor(traffic, false, "80 7D 80 08");
        assertEquals(List.of("80 7D 80 08"), traffic.quiet().stream().map(Dxp38PartsTest::hex).toList());
    }

    // ---- what the program is told about it

    @Test
    void theModem() {
        Dxp38Modem type = new Dxp38Modem();
        assertEquals("dxp38", type.id());
        assertEquals("HAL DXP38 (untested)", type.listedName());
        assertEquals("DXP38", type.folder());
        assertEquals(Set.of(Feature.LISTEN, Feature.LONG_PATH, Feature.SEIZE, Feature.XMIT_INHIBIT), type.features());
        assertEquals(Fec.pactor1(100, 2), type.fec().standard().fec());
        assertEquals("Normal", type.fec().standard().name());
        assertEquals(8, type.fec().custom().size());
        assertTrue(type.fec().allows(Fec.pactor1(200, 5)));
        assertFalse(type.fec().allows(Fec.pactor1(100, 1)));
        assertFalse(type.fec().allows(Fec.pactor1(100, 6)));
        // 80 tries over the long path take 112 s, and the program must not give up before the modem.
        assertTrue(type.noAnswerSeconds() >= 112);
        for (ModemAction action : ModemAction.values()) {
            assertFalse(type.how(action).isEmpty(), action.name());
        }
        // No settings editor, no commands in macros, no tools.
        assertNull(type.parameters(null, null));
        assertEquals("", type.macroHelp());
        assertEquals(List.of(), type.tools());
        assertEquals(1, type.commandBoxes().size());

        OptionValues options = new OptionValues();
        assertEquals(9600, options.get(Dxp38Modem.PORT.baud));
        assertEquals("RTS_CTS", options.get(Dxp38Modem.PORT.flowControl));
        assertNotNull(type.notReady(options));
        options.set(Dxp38Modem.PORT.port, "COM5");
        assertNull(type.notReady(options));
    }
}

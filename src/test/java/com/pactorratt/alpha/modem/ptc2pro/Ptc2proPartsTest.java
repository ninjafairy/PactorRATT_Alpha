package com.pactorratt.alpha.modem.ptc2pro;

import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Activity;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.SettingsBackup;
import com.pactorratt.alpha.modem.ptc2pro.OwnSettings.Change;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The parts of the driver that need no modem. */
class Ptc2proPartsTest {

    private static LinkState state(String hex, Fec fec) {
        return Status.of(HexFormat.ofDelimiter(" ").parseHex(hex)).state(fec);
    }

    @Test
    void whatTheStatusMeans() {
        // As a PTC-II gave them: listening, then sending FEC, idle and with text.
        assertEquals(new LinkState(Mode.LISTEN, "listen", null, Activity.LISTENING, null), state("E7 00 01 80", null));
        // Listening and hearing FEC: idle, a request and traffic. Not listening: a quiet channel, and a busy one.
        assertEquals(Activity.IDLE, state("E3 00 01 80", null).activity());
        assertEquals(Activity.REQUEST, state("E1 00 01 80", null).activity());
        assertEquals(Activity.TRAFFIC, state("E2 00 01 80", null).activity());
        assertEquals(new LinkState(Mode.STANDBY, "standby", null, Activity.STANDBY, null), state("87 00 01 80", null));
        assertEquals(Activity.STANDBY, state("F7 00 01 80", null).activity());
        assertEquals(new LinkState(Mode.FEC, "Pactor FEC", null, Activity.IDLE, null), state("CB 00 00 80", null));
        assertEquals(new LinkState.Speed("P-II 400", 400),
                state("CA 00 00 80", new Fec(2, 400, Fec.Cycle.LONG, 3)).speed());
        // Calling. The manual doesn't mention that it looks like this.
        assertEquals(new LinkState(Mode.ARQ, "calling", null, Activity.PHASING, null), state("8F 00 01 80", null));
        assertTrue(Status.of(new byte[] {(byte) 0x8F}).busy());
        assertFalse(Status.of(new byte[] {(byte) 0x87}).busy());
        assertFalse(Status.of(new byte[] {(byte) 0xE7}).busy());
        // From the manual: another station heard while in standby, and links.
        assertEquals(Mode.STANDBY, state("F7 00 00 80", null).mode());
        assertEquals(Mode.OTHER, state("D7 00 00 80", null).mode());
        assertEquals(new LinkState(Mode.ARQ, "Pactor ARQ", Role.ISS, Activity.TRAFFIC,
                new LinkState.Speed("P-I 200", 200)), state("AA 01 01 80", null));
        assertEquals(new LinkState(Mode.ARQ, "Pactor ARQ", Role.IRS, Activity.CHANGEOVER,
                new LinkState.Speed("P-II 800", 800)), state("A4 02 03 80", null));
        assertEquals("P-III SL6", state("A4 03 05 80", null).speed().label());
        assertNull(state("A4 00 00 80", null).speed());
    }

    /** The numbers in the manual (6.102). */
    @Test
    void theModeForEachWayToSendFec() {
        assertEquals(1, Ptc2proModem.unproto(Fec.pactor1(100, 2)));
        assertEquals(2, Ptc2proModem.unproto(Fec.pactor1(200, 5)));
        assertEquals(3, Ptc2proModem.unproto(new Fec(2, 100, Fec.Cycle.SHORT, 1)));
        assertEquals(6, Ptc2proModem.unproto(new Fec(2, 800, Fec.Cycle.SHORT, 1)));
        assertEquals(7, Ptc2proModem.unproto(new Fec(2, 100, Fec.Cycle.LONG, 1)));
        assertEquals(10, Ptc2proModem.unproto(new Fec(2, 800, Fec.Cycle.LONG, 1)));
        assertEquals(30, Ptc2proModem.unproto(new Fec(3, 1, Fec.Cycle.SHORT, 1)));
        assertEquals(41, Ptc2proModem.unproto(new Fec(3, 6, Fec.Cycle.LONG, 1)));
        assertEquals(50, Ptc2proModem.FEC_WITHOUT_LICENSE.custom().size());
        assertEquals(110, Ptc2proModem.FEC_WITH_LICENSE.custom().size());
        assertTrue(Ptc2proModem.FEC_WITHOUT_LICENSE.custom().stream().noneMatch(fec -> fec.level() == 3));
        assertTrue(Ptc2proModem.FEC_WITH_LICENSE.custom().contains(Ptc2proModem.FEC_WITH_LICENSE.standard().fec()));
    }

    @Test
    void commandsThatWouldEndTheConnectionAreRefused() {
        for (String refused : List.of("JHOST0", "jhost 0", "#JHOST0", "#jho", "J0", "@K", "@k1", "G", "G3", "", "  ",
                "PSKA 100", "PSKAMPL", "MYLEVEL 1", "Box 1", "#PAC", "#packet", "#FAX", "#AUDIO",
                "#RESTART", "#REST", "#RESE", "#BOOT", "#UPDATE", "#SERB 9600", "#A", "#AMTOR", "#BAU 45", "#FEC",
                "#MONITOR", "# RESTART", "#CWID 1\rJHOST0", "#OFF", "#off", "OFF", "#TRX", "PR", "PT", "@F1", "@f 17")) {
            assertNotNull(Commands.refusal(refused), refused);
        }
        for (String fine : List.of("#CWID 1 2", "#PSKA 100", "#MYLEVEL 2", "#MAXERR 70", "#APOWER 0", "#AQRG 1",
                "#FSKA 60", "#MODE 0", "#BOX 0", "#CMSG 0", "%O", "%C", "%L 1", "%V", "V", "L", "I", "C N0CALL", "D",
                "@B", "M UI", "#U 1", "#DD", "#TXD 4", "#CWSPEED 100", "#TONES 4", "#REMOTE 2", "T 1:200", "%P 2",
                "@F", "@F0")) {
            assertNull(Commands.refusal(fine), fine);
        }
    }

    @Test
    void whichCommandsCanChangeASetting() {
        for (String plain : List.of("%O", "%C", "%V", "%Q", "%I", "%T", "C N0CALL", "D", "L", "V", "@B", "#DD", "#U 1", "#D")) {
            assertFalse(Commands.mayChangeASetting(plain), plain);
        }
        for (String change : List.of("#CWID 1 2", "#TXD 4", "I N0CALL", "%L 1", "#DCD 1", "#UM 0", "T 100")) {
            assertTrue(Commands.mayChangeASetting(change), change);
        }
    }

    /** Each as a PTC-II or a PTC-IIe showed it, and as it has to be typed to set it. */
    @Test
    void theValueInEachAnswer() {
        Map<String, String> shown = Map.of("PHASE", "*** INTERNAL CLOCK ADJUSTMENT: -3 PPM / DEFAULT: 0 PPM\n*** TOTAL PHASE CORRECTION (x 0.625 MS): 7",
                "CWID", "*** CWID-PARAMETERS: 4  2", "MYSELC", "*MYCALL: (SCSP=SCSP)", "MYCALL", "Mycall: >N0CALL<",
                "TXDELAY", "TX-DELAY: 31  (155 msec)", "ESCCHR", "ESCAPE-CHARACTER = ASCII: 27",
                "MODE", "*** PACTOR-TRANSMISSION-MODE (0=ASCII/1=HUFFMAN/2=PMC): 2",
                "MYLEVEL", "*** HIGHEST POSSIBLE PACTOR LINK LEVEL: 2\n*** LINK LEVEL OF ACTUAL/LAST LINK: 0",
                "LIN", "*** AUTO NEWLINE AFTER (CHARACTERS): 128\n*** THAT MEANS, AUTO NEWLINE IS DISABLED");
        Map<String, String> value = Map.of("PHASE", "-3", "CWID", "4 2", "MYSELC", "SCSP", "MYCALL", "N0CALL",
                "TXDELAY", "31", "ESCCHR", "27", "MODE", "2", "MYLEVEL", "2", "LIN", "128");
        shown.forEach((command, text) -> assertEquals(value.get(command), ModemSettings.value(command, text), command));
        assertEquals("3", ModemSettings.value("PHASE", "*** INTERNAL CLOCK ADJUSTMENT: +3 PPM / DEFAULT: +3 PPM"));
        assertEquals("AUTO", ModemSettings.value("SERBAUD", "Baudrate setting:  57600 BD (auto)"));
        assertEquals("9600", ModemSettings.value("SERBAUD", "Baudrate setting:   9600 BD"));
        assertNull(ModemSettings.value("TXDELAY", "*** ERROR: PSE TYPE HELP"));
        // In both of the modem's ways to end an answer, and with an empty line at the start and in the middle.
        assertEquals("Hello#de N0CALL", ModemSettings.value("CTEXT", "\rConnect-Text:\r-------------\rHello\rde N0CALL\r\u0004 \r"));
        // The same with a line feed after each line, as with LFIGNORE at 1. From a real one.
        assertEquals("#Hello##73 ", ModemSettings.value("CTEXT",
                "\r\nConnect-Text:\r\n-------------\r\n\r\nHello\r\n\r\n73 \r\n\u0004\r\n"));
        assertEquals("#Hello##73", ModemSettings.value("CTEXT", "\rConnect-Text:\r-------------\r\rHello\r\r73\r\r"));
    }

    @Test
    void theModemsOwnSettingsAreKeptInAFile(@TempDir Path folder) throws Exception {
        Path file = ModemFolder.in(folder).resolve(OwnSettings.FILE_NAME);
        OwnSettings own = new OwnSettings(folder);
        own.take(Map.of("PSKAMPL", "15", "MYCALL", "N0CALL", "TXDELAY", "31", "CTEXT", "##in = the = middle# "));
        own.change("PSKAMPL", "140");
        own.change("MYCALL", "N0AAA");
        own.change("TXDELAY", "31");
        own.change("UNKNOWN", "1");
        assertEquals(Map.of("PSKAMPL", new Change("15", "140"), "MYCALL", new Change("N0CALL", "N0AAA")), own.changes());
        own.save();

        // The next connect finds the modem with one of ours, one that someone changed since, and one that is new.
        OwnSettings next = new OwnSettings(folder);
        next.take(Map.of("PSKAMPL", "140", "MYCALL", "N0XXX", "TXDELAY", "31", "CTEXT", "x"));
        assertEquals(Map.of("PSKAMPL", "15", "MYCALL", "N0XXX", "TXDELAY", "31", "CTEXT", "x"), next.all());
        assertEquals(Map.of("PSKAMPL", new Change("15", "140")), next.changes());
        assertTrue(Files.readString(file).contains("CTEXT = ##in = the = middle# \r\n"));
        next.done();
        assertFalse(Files.exists(file));
    }

    /** The first build with the PTC-II's driver could leave one. What is in it is another modem's. */
    @Test
    void whatAPtc2LeftBehindIsNotOurs(@TempDir Path folder) throws Exception {
        Path others = folder.resolve("ptc2-restore.txt");
        Files.writeString(others, "PSKAMPL = 15 / 140\nBOX = 1 / 0\n");
        OwnSettings own = new OwnSettings(folder);
        own.take(Map.of("PSKAMPL", "140", "BOX", "0"));
        assertEquals(Map.of("PSKAMPL", "140", "BOX", "0"), own.all());
        own.save();
        own.done();
        assertTrue(Files.exists(others));
    }

    /** Nothing has to go back then. */
    @Test
    void thereIsNoFileWhileTheModemHasOnlyItsOwn(@TempDir Path folder) throws Exception {
        Path file = ModemFolder.in(folder).resolve(OwnSettings.FILE_NAME);
        OwnSettings own = new OwnSettings(folder);
        own.take(Map.of("TXDELAY", "31"));
        own.save();
        assertFalse(Files.exists(file));
        own.change("TXDELAY", "4");
        own.save();
        assertTrue(Files.exists(file));
        own.change("TXDELAY", "31");
        own.save();
        assertFalse(Files.exists(file));
    }

    @Test
    void fiveBackupsAreKept(@TempDir Path folder) throws Exception {
        Backups backups = new Backups(folder, ModemFolder.NAME);
        assertEquals(List.of(), backups.all());
        for (int i = 1; i <= 7; i++) {
            backups.add("PTC-IIpro 4.1r, N0CALL", Map.of("TXDELAY", String.valueOf(i), "CTEXT", " two  spaces #"));
        }
        assertEquals(List.of("7", "6", "5", "4", "3"), backups.all().stream().map(b -> b.values().get("TXDELAY")).toList());
        assertEquals(List.of("settings-backup.1", "settings-backup.2", "settings-backup.3", "settings-backup.4",
                "settings-backup.5"), backups.all().stream().map(SettingsBackup::file).toList());
        SettingsBackup newest = backups.all().getFirst();
        assertEquals("PTC-IIpro 4.1r, N0CALL", newest.modem());
        assertTrue(newest.made().matches("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d"), newest.made());
        assertEquals(" two  spaces #", newest.values().get("CTEXT"));
        try (Stream<Path> files = Files.list(ModemFolder.in(folder))) {
            assertEquals(5, files.count());
        }
    }

    @Test
    void theInitFile(@TempDir Path folder) throws Exception {
        InitFile init = new InitFile(folder, false);
        List<String> problems = new ArrayList<>();
        assertEquals(Map.of(), init.read(problems));
        init.ensure();
        assertEquals(Map.of(), init.read(problems));
        init.set("TXDELAY", "4");
        init.set("CWID", "4 2");
        assertEquals(Map.of("TXDELAY", "4", "CWID", "4 2"), init.read(problems));
        assertEquals(List.of(), problems);

        // What the user wrote stays, also around a change.
        Path file = ModemFolder.in(folder).resolve(InitFile.FILE_NAME);
        Files.writeString(file, """
                # mine
                TXDELAY = 9
                [INIT]
                ; for the old radio
                 txdelay=5
                PHASE = -120
                MAXERR = 20
                TXDELAY 7
                PSKAMPL = 100
                LOCK = 1
                RESTART = 1
                CWID = 9 9

                [LATER]
                CSDELAY = 9
                """);
        assertEquals(Map.of("TXDELAY", "5", "PHASE", "-120"), init.read(problems));
        assertEquals(6, problems.size(), problems.toString());
        assertEquals("MAXERR = 20: must be 30 to 254.", problems.getFirst());
        init.set("TXDELAY", "4");
        init.set("PHASE", null);
        init.set("CSDELAY", "5");
        assertEquals("""
                # mine
                TXDELAY = 9
                [INIT]
                ; for the old radio
                TXDELAY = 4
                MAXERR = 20
                TXDELAY 7
                PSKAMPL = 100
                LOCK = 1
                RESTART = 1
                CWID = 9 9
                CSDELAY = 5

                [LATER]
                CSDELAY = 9
                """, Files.readString(file).replace("\r\n", "\n"));
    }

    @Test
    void everySettingInTheEditorHasTheManualsText(@TempDir Path folder) throws Exception {
        OptionValues options = new OptionValues();
        ModemParameters parameters = new Parameters(folder, options, false);
        List<ModemParameter> free = parameters.all().stream().filter(parameter -> parameter.changeable()).toList();
        assertEquals(28, free.size());
        for (ModemParameter parameter : free) {
            assertTrue(parameter.manual().startsWith("Default setting: " + parameter.factory()), parameter.key());
            assertTrue(parameter.manual().contains("manual 4.0, section 6."), parameter.key());
            assertNull(parameters.problem(parameter, parameter.factory()), parameter.key());
            assertNotNull(parameters.problem(parameter, "x"), parameter.key());
            assertNotNull(parameters.problem(parameter, "99999"), parameter.key());
            assertNull(parameters.modems(parameter));
            assertNull(parameters.chosen(parameter));
            parameters.choose(parameter, parameter.factory());
            assertEquals(parameter.factory(), parameters.chosen(parameter), parameter.key());
            for (ModemParameter.Choice choice : parameter.choices()) {
                assertNull(parameters.problem(parameter, choice.value()));
            }
        }
        // The audio levels are options, so that they are the same under Settings, Modem.
        assertEquals(140, options.get(Ptc2proModem.PSK_LEVEL));
        assertFalse(Files.readString(ModemFolder.in(folder).resolve(InitFile.FILE_NAME)).contains("PSKAMPL"));
        for (ModemParameter parameter : free) {
            parameters.choose(parameter, null);
            assertNull(parameters.chosen(parameter));
        }
        assertNull(options.get(Ptc2proModem.PSK_LEVEL));
        assertThrows(IOException.class, () -> parameters.choose(named(parameters, "LOCK"), "1"));
    }

    /** What this modem's manual has and a PTC-IIe's doesn't, and what it allows. */
    @Test
    void theLimitsAreThisModems(@TempDir Path folder) {
        ModemParameters parameters = new Parameters(folder, new OptionValues(), false);
        ModemParameter tones = named(parameters, "TONES");
        assertEquals(6, tones.choices().size());
        assertEquals("4 – Pactor-III, 1400/1600 Hz, recommended", tones.choices().get(4).toString());
        assertTrue(tones.manual().contains("switch to PACTOR-III during link establishment if the TOnes parameter is "
                + "greater than 2!"), tones.manual());
        assertTrue(tones.manual().endsWith("(SCS PTC-IIpro manual 4.0, section 6.97)"), tones.manual());
        assertNotNull(parameters.problem(tones, "6"));
        for (String level : List.of("PSKAMPL", "FSKAMPL")) {
            ModemParameter audio = named(parameters, level);
            assertEquals("30 to 3000", audio.allowed());
            assertNotNull(parameters.problem(audio, "29"));
            assertNull(parameters.problem(audio, "30"));
            assertNull(parameters.problem(audio, "3000"));
            assertNotNull(parameters.problem(audio, "3001"));
        }
    }

    private static ModemParameter named(ModemParameters parameters, String key) {
        return parameters.all().stream().filter(parameter -> parameter.key().equals(key)).findFirst().orElseThrow();
    }

    /** The Debug Monitor shows what happens, not the questions that are asked all the time. */
    @Test
    void theDebugMonitorLeavesOutPolls() {
        HostTraffic traffic = new HostTraffic();
        byte[] poll = CrcPacket.toModem(255, CrcPacket.COMMAND, new byte[] {'G'});
        byte[] statusPoll = CrcPacket.toModem(254, CrcPacket.COMMAND, new byte[] {'G', '3'});
        byte[] nothingNew = packet("FF 01 00 00 00");
        byte[] status = packet("FE 07 03 E7 00 01 80 00 00");
        byte[] text = packet("1F 07 01 48 49 00 00");
        assertEquals(List.of(), shown(traffic.read(true, poll)));
        assertEquals(List.of(), shown(traffic.read(false, nothingNew)));
        assertEquals(List.of(), shown(traffic.read(true, statusPoll)));
        assertEquals(1, traffic.read(false, status).size());
        traffic.read(true, statusPoll);
        assertEquals(0, traffic.read(false, status).size());
        traffic.read(true, CrcPacket.toModem(31, CrcPacket.COMMAND, new byte[] {'G'}));
        List<byte[]> got = new ArrayList<>();
        for (byte b : text) {
            got.addAll(traffic.read(false, new byte[] {b}));
        }
        assertEquals(shown(List.of(text)), shown(got));
        byte[] command = CrcPacket.toModem(31, CrcPacket.COMMAND, "#PSKA 100".getBytes(StandardCharsets.US_ASCII));
        assertEquals(1, traffic.read(true, command).size());
        assertEquals(1, traffic.read(false, packet("1F 00 00 00")).size());
        // At the prompt.
        assertEquals(1, traffic.read(true, "MYCALL\r".getBytes(StandardCharsets.US_ASCII)).size());
        assertEquals(List.of(), traffic.read(false, "\rMycall: ".getBytes(StandardCharsets.US_ASCII)));
        assertEquals(List.of(), traffic.read(false, ">N0CALL<".getBytes(StandardCharsets.US_ASCII)));
        assertEquals("\rMycall: >N0CALL<", new String(traffic.quiet().getFirst(), StandardCharsets.US_ASCII));
    }

    private static byte[] packet(String hexWithRoomForTheCrc) {
        return CrcPacket.finished(HexFormat.ofDelimiter(" ").parseHex(hexWithRoomForTheCrc));
    }

    private static List<String> shown(List<byte[]> messages) {
        return messages.stream().map(HexFormat.of()::formatHex).toList();
    }
}

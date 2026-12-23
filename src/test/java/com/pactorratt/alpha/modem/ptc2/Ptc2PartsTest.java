package com.pactorratt.alpha.modem.ptc2;

import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Activity;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.modem.ptc2.ChangedSettings.Change;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The parts of the driver that need no modem. */
class Ptc2PartsTest {

    private static LinkState state(String hex, Fec fec) {
        return Status.of(HexFormat.ofDelimiter(" ").parseHex(hex)).state(fec);
    }

    @Test
    void whatTheStatusMeans() {
        // As the real one gave them: listening, then sending FEC, idle and with text.
        assertEquals(new LinkState(Mode.LISTEN, "listen", null, Activity.STANDBY, null), state("E7 00 01 80", null));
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
        assertEquals(1, Ptc2Modem.unproto(Fec.pactor1(100, 2)));
        assertEquals(2, Ptc2Modem.unproto(Fec.pactor1(200, 5)));
        assertEquals(3, Ptc2Modem.unproto(new Fec(2, 100, Fec.Cycle.SHORT, 1)));
        assertEquals(6, Ptc2Modem.unproto(new Fec(2, 800, Fec.Cycle.SHORT, 1)));
        assertEquals(7, Ptc2Modem.unproto(new Fec(2, 100, Fec.Cycle.LONG, 1)));
        assertEquals(10, Ptc2Modem.unproto(new Fec(2, 800, Fec.Cycle.LONG, 1)));
        assertEquals(30, Ptc2Modem.unproto(new Fec(3, 1, Fec.Cycle.SHORT, 1)));
        assertEquals(41, Ptc2Modem.unproto(new Fec(3, 6, Fec.Cycle.LONG, 1)));
        assertEquals(50, Ptc2Modem.FEC_WITHOUT_LICENSE.custom().size());
        assertEquals(110, Ptc2Modem.FEC_WITH_LICENSE.custom().size());
        assertTrue(Ptc2Modem.FEC_WITHOUT_LICENSE.custom().stream().noneMatch(fec -> fec.level() == 3));
        assertTrue(Ptc2Modem.FEC_WITH_LICENSE.custom().contains(Ptc2Modem.FEC_WITH_LICENSE.standard().fec()));
    }

    @Test
    void commandsThatWouldEndTheConnectionAreRefused() {
        for (String refused : List.of("JHOST0", "jhost 0", "#JHOST0", "#jho", "J0", "@K", "@k1", "G", "G3", "", "  ",
                "PSKA 100", "PSKAMPL", "MYLEVEL 1", "Box 1", "#PAC", "#packet", "#FAX", "#AUDIO",
                "#RESTART", "#REST", "#RESE", "#BOOT", "#UPDATE", "#SERB 9600", "#A", "#AMTOR", "#BAU 45", "#FEC",
                "#MONITOR", "# RESTART", "#CWID 1\rJHOST0")) {
            assertNotNull(Commands.refusal(refused), refused);
        }
        for (String fine : List.of("#CWID 1 2", "#PSKA 100", "#MYLEVEL 2", "#MAXERR 70", "#APOWER 0", "#AQRG 1",
                "#FSKA 60", "#MODE 0", "#BOX 0", "#CMSG 0", "%O", "%C", "%L 1", "%V", "V", "L", "I", "C N0CALL", "D",
                "@B", "M UI", "#U 1", "#DD", "#TXD 4", "#CWSPEED 100")) {
            assertNull(Commands.refusal(fine), fine);
        }
    }

    @Test
    void theModemsOwnValuesAreKeptInAFile(@TempDir Path folder) throws Exception {
        ChangedSettings changed = new ChangedSettings(folder);
        changed.add(Setting.PSK_LEVEL, "15", "140");
        changed.add(Setting.CALLSIGN, "N0CALL", "N0AAA");
        changed.save();
        Map<Setting, Change> left = ChangedSettings.leftBehind(folder);
        assertEquals(Map.of(Setting.PSK_LEVEL, new Change("15", "140"), Setting.CALLSIGN, new Change("N0CALL", "N0AAA")), left);
        // It still has ours, someone changed it since, and one that wasn't changed.
        assertEquals("15", ChangedSettings.own(left.get(Setting.PSK_LEVEL), "140"));
        assertEquals("90", ChangedSettings.own(left.get(Setting.PSK_LEVEL), "90"));
        assertEquals("1", ChangedSettings.own(left.get(Setting.LISTEN), "1"));
        changed.putBack(Setting.PSK_LEVEL);
        changed.putBack(Setting.CALLSIGN);
        changed.save();
        assertFalse(Files.exists(folder.resolve(ChangedSettings.FILE_NAME)));
        Files.writeString(folder.resolve(ChangedSettings.FILE_NAME), "PSKAMPL = 15\nnonsense\n\nBOX = 1 / 0\n");
        assertEquals(Map.of(Setting.DIRECT_BOX, new Change("1", "0")), ChangedSettings.leftBehind(folder));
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

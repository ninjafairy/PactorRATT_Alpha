package com.pactorratt.alpha.testrig;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CaptureScriptTest {

    private static final String TC = "t TX 01 4F 54 43 17\n";
    private static final String RC = "t TX 01 4F 52 43 17\n";
    private static final String OP = "t TX 01 4F 4F 50 17\n";

    private static List<String> script(String capture) {
        return CaptureScript.of(capture, "N0AAA", "N0BBB");
    }

    @Test
    void keepsActionsAndCommandsButNotPollsOrReplies() {
        assertEquals(List.of("== arq: press Seize link", "cmd AG"),
                script(OP + "t DO arq: press Seize link\n" + OP + "t TX 01 4F 41 47 17\nt RX 01 4F 41 47 00 17\n"
                        + "t UI arq notice: Seize\n" + OP));
    }

    @Test
    void showsTextWithItsControlCharactersAndEscapes() {
        assertEquals(List.of("data $20 hi\\r<17><04>"), script("t TX 01 20 68 69 0D 10 17 04 17\n"));
    }

    /** So the recordings stay good when a button gets another name. */
    @Test
    void anOldRecordingHasTheNamesOfToday() {
        assertEquals(List.of("== menu: Modem > Connect", "== arq: press Disconnect anyway", "== arq: press Disconnect now",
                        "== arq: press Send", "== fec: type compose \"hi\"", "== fec: press Send FEC"),
                script("t DO menu: TNC > Connect\nt DO arq: press Disconnect\nt DO arq: press Disconnect now\n"
                        + "t DO arq: press Send\nt DO fec: type compose \"hi\"\nt DO fec: press Send\nt DO fec: press Send FEC\n"));
    }

    @Test
    void replacesCallsigns() {
        assertEquals(List.of("== main: type callsign \"{B}\"", "cmd PG{B}"),
                script("t DO main: type callsign \"N0BBB\"\nt TX 01 4F 50 47 4E 30 42 42 42 17\n"));
    }

    @Test
    void abortRoundsCountOnce() {
        assertEquals(List.of("cmd TC", "cmd RC", "cmd TC"), script(TC + RC + OP + TC + RC + OP + TC + RC + TC));
    }

    @Test
    void readsTheFirmwareFromItsReplies() {
        assertEquals("93 12 01 C2", CaptureScript.firmware(
                "t RX 01 4F 4D 4D 24 39 33 17\nt RX 01 4F 4D 4D\nt RX 24 31 32 17\n"
                        + "t RX 01 4F 4D 4D 24 30 31 17\nt RX 01 4F 4D 4D 24 43 32 17\n"));
        assertEquals("", CaptureScript.firmware("t RX 01 4F 54 43 00 17\n"));
    }

    @Test
    void differenceNamesTheFirstLineThatChanged() {
        assertNull(CaptureScript.difference(List.of("cmd AG"), List.of("cmd AG")));
        assertEquals("line 2: expected [cmd AG] but got nothing more",
                CaptureScript.difference(List.of("cmd TC", "cmd AG"), List.of("cmd TC")));
    }
}

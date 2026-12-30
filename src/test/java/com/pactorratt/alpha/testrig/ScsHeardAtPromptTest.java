package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.SettingsBackup;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.dragon.DragonModem;
import com.pactorratt.alpha.modem.ptc2.Ptc2Modem;
import com.pactorratt.alpha.modem.ptc2e.Ptc2eModem;
import com.pactorratt.alpha.modem.ptc2ex.Ptc2exModem;
import com.pactorratt.alpha.modem.ptc2pro.Ptc2proModem;
import com.pactorratt.alpha.modem.ptc2usb.Ptc2usbModem;
import com.pactorratt.alpha.modem.ptc3usb.Ptc3usbModem;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.SerialByteListener;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With {@code LISTEN} on, as in a new modem, an SCS modem shows at its prompt what it hears of others. On 2026-12-29 a call to
 * somebody else made a real PTC-II's connect fail. All seven drivers, since each is a copy.
 */
@Execution(ExecutionMode.CONCURRENT)
class ScsHeardAtPromptTest {

    private enum Kind {
        PTC2(new Ptc2Modem(), "A"),
        PTC2E(new Ptc2eModem(), "C"),
        PTC2EX(new Ptc2exModem(), "D"),
        PTC2PRO(new Ptc2proModem(), "B"),
        PTC2USB(new Ptc2usbModem(), "E"),
        PTC3USB(new Ptc3usbModem(), "L"),
        DRAGON(new DragonModem(), "H");

        private final ModemType type;
        private final String letter;

        Kind(ModemType type, String letter) {
            this.type = type;
            this.letter = letter;
        }
    }

    @TempDir
    Path folder;
    private SimPtc2 modem;
    private SimDragon dragon;

    private void start(Kind kind) {
        SimAir air = SimAir.pair()[0];
        dragon = kind == Kind.DRAGON ? new SimDragon(air) : null;
        modem = dragon != null ? dragon.inside : kind == Kind.PTC2 ? new SimPtc2(air) : new SimPtc2(air).model(kind.letter);
        modem.set("LISTEN", "1");
        modem.set("CWSPEED", "123");
        modem.set("PHASE", "3");
    }

    private Map<String, String> has() {
        return dragon != null ? dragon.settings() : modem.settings();
    }

    private DriverContext context() {
        return new DriverContext(new DebugLog(folder), folder, () -> dragon != null ? dragon : modem, null, note -> {
        });
    }

    /** A callsign that starts with a digit looks like the number of a setting, and so does a report in somebody's text. */
    @ParameterizedTest
    @EnumSource
    void whatItHearsChangesNothing(Kind kind) throws Exception {
        start(kind);
        Map<String, String> before = has();
        for (String hears : List.of("[CONNECT FRAME:  N0ZZZ]", "[CONNECT FRAME:  4X1AB]", "\u0002UR RST: 599 599 QTH: 12 \u0001", "LOCK: 1 AND LISTEN")) {
            modem.hears = hears;
            RecordingPrompts prompts = new RecordingPrompts(true);
            ModemDriver driver = kind.type.driver(context());
            try {
                var result = driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), prompts, new RecordingListener());
                assertTrue(result.connected(), hears + ": " + result.message());
                assertEquals(List.of(), prompts.said, hears);
                assertEquals("0", modem.get("LISTEN"));
                // So that it is on when Hostmode ends.
                driver.setListen(true);
            } finally {
                driver.close(false);
            }
            assertEquals(before, has(), hears);
        }
        assertEquals(List.of(), modem.wrong);
        // Each connect made a backup, and all are the same.
        Set<String> kept = kind.type.parameters(folder, new OptionValues()).backups().stream()
                .map(backup -> backup.values().get("CWSPEED") + " " + backup.values().get("PHASE") + " " + backup.values().get("LISTEN"))
                .collect(Collectors.toSet());
        assertEquals(Set.of("123 3 1"), kept);
        assertFalse(leftBehind());
    }

    private boolean leftBehind() throws Exception {
        try (var files = Files.walk(folder)) {
            return files.anyMatch(file -> file.endsWith("settings-backup-restore"));
        }
    }

    /** What a crash left on the modem is told apart from its own, with {@code LISTEN} on or off when that happened. */
    @ParameterizedTest
    @EnumSource
    void afterACrashItGetsItsOwnBack(Kind kind) throws Exception {
        start(kind);
        Map<String, String> before = has();
        modem.hears = "[CONNECT FRAME:  4X1AB]";
        for (boolean listening : new boolean[] {false, true}) {
            ModemDriver crashed = kind.type.driver(context());
            assertTrue(crashed.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), new RecordingPrompts(true), new RecordingListener()).connected());
            crashed.setListen(listening);
            // The program is gone, and the modem stays in Hostmode.
            modem.close();
            crashed.close(false);
            assertTrue(modem.isInHostmode());
            assertEquals(listening ? "1" : "0", modem.get("LISTEN"));
            assertTrue(leftBehind());
            ModemDriver driver = kind.type.driver(context());
            assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), new RecordingPrompts(true), new RecordingListener()).connected());
            driver.close(false);
            assertEquals(before, has());
            assertFalse(leftBehind());
        }
    }

    /** {@code LISTEN} is changed before anything else is known, so nothing may get lost wherever the connect ends. */
    @ParameterizedTest
    @EnumSource
    void endingAtAnyOfTheFirstLinesLosesNothing(Kind kind) throws Exception {
        start(kind);
        modem.set("LOCK", "1");
        Map<String, String> before = has();
        for (int line : new int[] {2, 3, 4, 5, 6, 7, 8, 30}) {
            for (boolean crash : new boolean[] {false, true}) {
                int[] typed = {0};
                SerialByteListener end = (transmit, data, offset, length) -> {
                    if (transmit && new String(data, offset, length, StandardCharsets.ISO_8859_1).endsWith("\r") && ++typed[0] == line) {
                        if (crash) {
                            link().close();
                        } else {
                            Thread.currentThread().interrupt();
                        }
                    }
                };
                link().addByteListener(end);
                ModemDriver driver = kind.type.driver(context());
                String where = "line " + line + (crash ? ", crash" : ", cancelled");
                try {
                    assertFalse(driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), new RecordingPrompts(true), new RecordingListener()).connected(), where);
                    assertTrue(crash, where);
                } catch (InterruptedException e) {
                    assertFalse(crash, where);
                }
                driver.close(false);
                link().removeByteListener(end);
                if (crash) {
                    ModemDriver next = kind.type.driver(context());
                    assertTrue(next.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), new RecordingPrompts(true), new RecordingListener()).connected(), where);
                    next.close(false);
                }
                assertEquals(before, has(), where);
                assertFalse(leftBehind(), where);
            }
        }
    }

    private ByteLink link() {
        return dragon != null ? dragon : modem;
    }

    /** Before a backup is restored, and while it is. */
    @ParameterizedTest
    @EnumSource
    void aBackupIsRestoredAsItIs(Kind kind) throws Exception {
        start(kind);
        Map<String, String> before = has();
        modem.hears = "\u0002UR RST: 599 599 QTH: 12 \u0001";
        try (SettingsVisit visit = kind.type.visitSettings(context(), new OptionValues(), new RecordingPrompts(true))) {
            assertEquals(before, has());
            var chosen = visit.differences(new SettingsBackup("", "", "", Map.of("CWSPEED", "140", "PHASE", "3", "LISTEN", "1")));
            assertEquals(List.of("CWSPEED"), chosen.stream().map(SettingsVisit.Difference::key).toList());
            assertEquals(List.of(), visit.restore(chosen));
            assertEquals("140", modem.get("CWSPEED"));
            assertEquals("1", modem.get("LISTEN"));
            chosen = visit.differences(new SettingsBackup("", "", "", Map.of("CWSPEED", "123", "LISTEN", "0")));
            assertEquals(2, chosen.size());
            assertEquals(List.of(), visit.restore(chosen));
        }
        assertEquals("0", modem.get("LISTEN"));
        assertFalse(leftBehind());
    }

    /** Whatever the modem says behind an answer, it is only asked again. */
    @ParameterizedTest
    @EnumSource
    void aCoveredPromptIsNoReasonToGiveUp(Kind kind) throws Exception {
        start(kind);
        Map<String, String> before = has();
        String[] found = new String[2];
        for (int i = 0; i < 2; i++) {
            modem.covered.addAll(i == 0 ? Set.of() : Set.of("VERSION #", "VERSION ##", "CTEXT", "PHASE", "LISTEN 0", "LISTEN 1"));
            RecordingPrompts prompts = new RecordingPrompts(true);
            ModemDriver driver = kind.type.driver(context());
            found[i] = driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), prompts, new RecordingListener()).toString();
            driver.close(false);
            assertEquals(List.of(), prompts.said);
            assertEquals(before, has());
            assertFalse(leftBehind());
        }
        // The same model and firmware too.
        assertEquals(found[0], found[1]);
        assertEquals(Set.of(), modem.covered.stream().filter(line -> !line.equals("VERSION ##")).collect(Collectors.toSet()));
        var backups = kind.type.parameters(folder, new OptionValues()).backups();
        assertEquals(backups.get(1).values(), backups.get(0).values());
    }

    /** Another program can leave it in its Packet menu, where a PTC-IIe does no Pactor. */
    @ParameterizedTest
    @EnumSource
    void itsPacketMenuIsLeft(Kind kind) throws Exception {
        start(kind);
        Map<String, String> before = has();
        modem.inPacket();
        ModemDriver driver = kind.type.driver(context());
        var result = driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), new RecordingPrompts(true), new RecordingListener());
        assertTrue(result.connected(), result.message());
        driver.close(false);
        assertEquals(before, has());
        assertEquals(List.of(), modem.wrong);
    }
}

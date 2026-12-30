package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.dragon.DragonModem;
import com.pactorratt.alpha.modem.ptc2.Ptc2Modem;
import com.pactorratt.alpha.modem.ptc2e.Ptc2eModem;
import com.pactorratt.alpha.modem.ptc2ex.Ptc2exModem;
import com.pactorratt.alpha.modem.ptc2pro.Ptc2proModem;
import com.pactorratt.alpha.modem.ptc2usb.Ptc2usbModem;
import com.pactorratt.alpha.modem.ptc3usb.Ptc3usbModem;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * After a call or link an SCS modem sends its callsign in Morse ({@code CWID}). Told to listen meanwhile, a real PTC-II
 * said that it only listens, and the next call lasted 4 s. So a change of Listen waits until it is quiet. All seven
 * drivers, since each is a copy.
 */
@Execution(ExecutionMode.CONCURRENT)
class ScsMorseIdTest {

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

    private static final int CALL_MS = 1_200;

    @TempDir
    Path folder;
    private final RecordingListener heard = new RecordingListener();
    private SimPtc2 modem;
    private ModemDriver driver;
    private ModemDriver other;

    private void connect(Kind kind, SimAir air) throws Exception {
        SimDragon dragon = kind == Kind.DRAGON ? new SimDragon(air) : null;
        modem = dragon != null ? dragon.inside : kind == Kind.PTC2 ? new SimPtc2(air) : new SimPtc2(air).model(kind.letter);
        modem.callTimeoutMs = CALL_MS;
        driver = open(kind.type, dragon != null ? dragon : modem, folder, "N0AAA", heard);
        modem.commands.clear();
    }

    private static ModemDriver open(ModemType type, TestLink port, Path folder, String callsign, RecordingListener heard)
            throws Exception {
        ModemDriver driver = type.driver(new DriverContext(new DebugLog(folder), folder, () -> port, null, note -> {
        }));
        var result = driver.open(OwnCalls.onlyPactor(callsign), new OptionValues(), new RecordingPrompts(true), heard);
        assertTrue(result.connected(), result.message());
        return driver;
    }

    @AfterEach
    void close() {
        driver.close(false);
        if (other != null) {
            other.close(false);
        }
        assertEquals(List.of(), modem.wrong);
    }

    private static void await(String what, BooleanSupplier until) throws InterruptedException {
        for (int i = 0; i < 400 && !until.getAsBoolean(); i++) {
            Thread.sleep(25);
        }
        assertTrue(until.getAsBoolean(), what);
    }

    private long callsFailed() {
        return heard.only("call").size();
    }

    /** @return how long it lasted */
    private long callNobody() throws Exception {
        long before = callsFailed();
        long started = System.nanoTime();
        driver.call("N0XXX", false);
        await("the end of the call", () -> callsFailed() > before);
        assertFalse(modem.sendsItsId(), "the call is over before the Morse ID is");
        return (System.nanoTime() - started) / 1_000_000;
    }

    @ParameterizedTest
    @EnumSource
    void listenDuringTheIdOfACallWaits(Kind kind) throws Exception {
        connect(kind, SimAir.pair()[0]);
        driver.call("N0XXX", false);
        await("the Morse ID", modem::sendsItsId);
        driver.setListen(true);
        assertFalse(modem.commands.contains("%L 1"), modem.commands.toString());
        assertEquals(0, callsFailed());
        await("the end of the call", () -> callsFailed() == 1);
        assertFalse(modem.sendsItsId());
        await("listening", () -> modem.commands.contains("%L 1"));
        assertTrue(callNobody() >= CALL_MS, "the next call was cut short");
    }

    /** The last word counts, and a call in the meantime isn't disturbed. */
    @ParameterizedTest
    @EnumSource
    void listenDuringACallWaits(Kind kind) throws Exception {
        connect(kind, SimAir.pair()[0]);
        driver.call("N0XXX", false);
        await("the call", modem::onTheAir);
        driver.setListen(true);
        driver.setListen(false);
        driver.setListen(true);
        Thread.sleep(300);
        assertEquals(List.of("C N0XXX"), modem.commands);
        await("the end of the call", () -> callsFailed() == 1);
        await("listening", () -> modem.commands.contains("%L 1"));
        assertFalse(modem.commands.contains("%L 0"), modem.commands.toString());
    }

    @ParameterizedTest
    @EnumSource
    void listenDuringTheIdOfALinkWaits(Kind kind) throws Exception {
        SimAir[] air = SimAir.pair();
        connect(kind, air[0]);
        Path theirs = Files.createDirectory(folder.resolve("other"));
        other = open(new Ptc2Modem(), new SimPtc2(air[1]), theirs, "N0BBB", new RecordingListener());
        // On a busy PC the answer can take longer than a call to nobody lasts here.
        modem.callTimeoutMs = 10_000;
        driver.call("N0BBB", false);
        await("the link", () -> !heard.only("up").isEmpty());
        modem.callTimeoutMs = CALL_MS;
        driver.sendThenDisconnect("");
        await("the Morse ID", () -> !heard.only("down").isEmpty() && modem.sendsItsId());
        driver.setListen(true);
        assertFalse(modem.commands.contains("%L 1"), modem.commands.toString());
        // Not to that station, which would answer.
        assertTrue(callNobody() >= CALL_MS, "the next call was cut short");
        await("listening", () -> modem.commands.contains("%L 1"));
    }
}

package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.LinkState;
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

import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With {@code STATUS} 2 an SCS modem says in Hostmode when its status has changed, so the drivers only ask for it then.
 * All seven, since each is a copy.
 */
@Execution(ExecutionMode.CONCURRENT)
class ScsStatusNewsTest {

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
    private final RecordingListener heard = new RecordingListener();
    private SimPtc2 modem;
    private ModemDriver driver;

    /** @param status the modem's own */
    private void connect(Kind kind, String status, boolean saysSo) throws Exception {
        SimAir air = SimAir.pair()[0];
        SimDragon dragon = kind == Kind.DRAGON ? new SimDragon(air) : null;
        modem = dragon != null ? dragon.inside : kind == Kind.PTC2 ? new SimPtc2(air) : new SimPtc2(air).model(kind.letter);
        modem.set("STATUS", status);
        modem.keepsItsStatusToItself = !saysSo;
        modem.callTimeoutMs = 1_500;
        TestLink port = dragon != null ? dragon : modem;
        driver = kind.type.driver(new DriverContext(new DebugLog(folder), folder, () -> port, null, note -> {
        }));
        var result = driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), new RecordingPrompts(true), heard);
        assertTrue(result.connected(), result.message());
    }

    @AfterEach
    void close() {
        driver.close(false);
        assertEquals(List.of(), modem.wrong);
    }

    private static void await(String what, BooleanSupplier until) throws InterruptedException {
        for (int i = 0; i < 100 && !until.getAsBoolean(); i++) {
            Thread.sleep(50);
        }
        assertTrue(until.getAsBoolean(), what);
    }

    private long times(LinkState.Mode mode) {
        return heard.states.stream().filter(state -> state.mode() == mode).count();
    }

    @ParameterizedTest
    @EnumSource
    void theModemGetsItsOwnBack(Kind kind) throws Exception {
        connect(kind, "0", true);
        assertEquals("2", modem.get("STATUS"));
        driver.close(false);
        assertEquals("0", modem.get("STATUS"));
    }

    @ParameterizedTest
    @EnumSource
    void theStatusIsReadWhenItChangedAndOnceASecond(Kind kind) throws Exception {
        connect(kind, "0", true);
        driver.setListen(true);
        await("listening", () -> times(LinkState.Mode.LISTEN) > 0);
        Thread.sleep(300);
        int before = modem.statusAsked.get();
        Thread.sleep(2_500);
        int asked = modem.statusAsked.get() - before;
        assertTrue(asked >= 2 && asked <= 4, asked + " times in 2.5 s with nothing new");
        // Its whole life is seen, though nobody asks all the time.
        driver.call("N0XXX", false);
        await("the call", () -> times(LinkState.Mode.ARQ) > 0);
        await("the end of the call", () -> !heard.only("call").isEmpty());
        await("listening again", () -> times(LinkState.Mode.LISTEN) > 1);
    }

    /** Another firmware may not know it. Then all goes on as it was before. */
    @ParameterizedTest
    @EnumSource
    void aModemThatDoesNotSaySoIsAskedAllTheTime(Kind kind) throws Exception {
        connect(kind, "2", false);
        int before = modem.statusAsked.get();
        Thread.sleep(1_500);
        int asked = modem.statusAsked.get() - before;
        assertTrue(asked >= 6, asked + " times in 1.5 s");
        driver.setListen(true);
        await("listening", () -> times(LinkState.Mode.LISTEN) > 0);
    }
}

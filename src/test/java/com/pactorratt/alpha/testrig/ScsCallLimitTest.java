package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameters;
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
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code MAXERR} 255 switches the limit of a call off. One that nobody answers would then go on for good, and the program
 * hides Cancel after its own time. So a modem never has it while connected, also when it is its own value, and gets it
 * back afterwards. All seven drivers, since each is a copy.
 */
@Execution(ExecutionMode.CONCURRENT)
class ScsCallLimitTest {

    private enum Kind {
        PTC2(Ptc2Modem::new, "A"),
        PTC2E(Ptc2eModem::new, "C"),
        PTC2EX(Ptc2exModem::new, "D"),
        PTC2PRO(Ptc2proModem::new, "B"),
        PTC2USB(Ptc2usbModem::new, "E"),
        PTC3USB(Ptc3usbModem::new, "L"),
        DRAGON(DragonModem::new, "H");

        private final Supplier<ModemType> make;
        private final String letter;

        Kind(Supplier<ModemType> make, String letter) {
            this.make = make;
            this.letter = letter;
        }
    }

    private static final int CALL_MS = 1_000;

    @TempDir
    Path folder;
    private final RecordingPrompts prompts = new RecordingPrompts(true);
    private final RecordingListener heard = new RecordingListener();
    /** Its own for each test: it knows how long a call can take, and the tests run at the same time. */
    private ModemType type;
    private SimPtc2 modem;
    private TestLink port;
    private ModemDriver driver;

    /** @param own what the modem itself has */
    private void modem(Kind kind, String own) {
        type = kind.make.get();
        SimAir air = SimAir.pair()[0];
        SimDragon dragon = kind == Kind.DRAGON ? new SimDragon(air) : null;
        modem = dragon != null ? dragon.inside : kind == Kind.PTC2 ? new SimPtc2(air) : new SimPtc2(air).model(kind.letter);
        port = dragon != null ? dragon : modem;
        modem.callTimeoutMs = CALL_MS;
        modem.set("MAXERR", own);
    }

    private void connect(Kind kind) throws Exception {
        driver = type.driver(new DriverContext(new DebugLog(folder), folder, () -> port, null, note -> {
        }));
        var result = driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), prompts, heard);
        assertTrue(result.connected(), result.message());
    }

    @AfterEach
    void close() {
        driver.close(false);
        assertEquals(List.of(), modem.wrong);
    }

    private ModemParameters parameters(Kind kind) {
        return type.parameters(folder, new OptionValues());
    }

    private static ModemParameter limit(ModemParameters parameters) {
        return parameters.all().stream().filter(parameter -> parameter.key().equals("MAXERR")).findFirst().orElseThrow();
    }

    @ParameterizedTest
    @EnumSource
    void aCallAlwaysEnds(Kind kind) throws Exception {
        modem(kind, "255");
        connect(kind);
        assertEquals("254", modem.get("MAXERR"));
        // What the program waits for before it hides Cancel: 254 tries of 1.25 s.
        assertEquals(318, type.noAnswerSeconds());
        ModemParameters shown = parameters(kind);
        assertEquals("255", shown.modems(limit(shown)));
        assertEquals("254", shown.usual(limit(shown)));
        driver.call("N0XXX", false);
        for (int i = 0; i < 400 && heard.only("call").isEmpty(); i++) {
            Thread.sleep(25);
        }
        assertEquals(1, heard.only("call").size(), "the modem has stopped calling");
        driver.close(false);
        assertEquals("255", modem.get("MAXERR"));
        assertEquals(List.of(), prompts.warnings);
    }

    @ParameterizedTest
    @EnumSource
    void anyOtherLimitIsLeftToTheModem(Kind kind) throws Exception {
        modem(kind, "70");
        connect(kind);
        assertEquals("70", modem.get("MAXERR"));
        ModemParameters shown = parameters(kind);
        assertNull(shown.usual(limit(shown)));
    }

    @ParameterizedTest
    @EnumSource
    void theUserCannotSwitchItOff(Kind kind) throws Exception {
        modem(kind, "70");
        ModemParameters parameters = parameters(kind);
        assertEquals("MAXERR must be 30 to 254.", parameters.problem(limit(parameters), "255"));
        assertNull(parameters.problem(limit(parameters), "254"));
        // From an older build, or written by hand.
        Path init = folder.resolve("modems").resolve(type.folder()).resolve("init.ini");
        Files.createDirectories(init.getParent());
        Files.writeString(init, "[INIT]\nMAXERR = 255\n");
        connect(kind);
        assertEquals("70", modem.get("MAXERR"));
        assertEquals(1, prompts.warnings.size());
        assertTrue(prompts.warnings.getFirst().contains("MAXERR = 255: must be 30 to 254."), prompts.warnings.getFirst());
    }

    /** Then calls go on for good after all, so the user has to know. */
    @ParameterizedTest
    @EnumSource
    void theUserIsToldWhenAModemKeepsIt(Kind kind) throws Exception {
        modem(kind, "255");
        modem.refused.add("MAXERR");
        connect(kind);
        assertEquals("255", modem.get("MAXERR"));
        assertEquals(1, prompts.warnings.size());
        assertTrue(prompts.warnings.getFirst().contains("didn't take it, and has 255."), prompts.warnings.getFirst());
    }

    /** "Use the modem's own" in the editor, while connected. Some drivers leave that for the next connect. */
    @ParameterizedTest
    @EnumSource
    void goingBackToTheModemsOwnKeepsTheLimit(Kind kind) throws Exception {
        modem(kind, "255");
        ModemParameters parameters = parameters(kind);
        parameters.choose(limit(parameters), "40");
        connect(kind);
        assertEquals("40", modem.get("MAXERR"));
        parameters.choose(limit(parameters), null);
        if (driver.setParameter("MAXERR", null)) {
            assertEquals("254", modem.get("MAXERR"));
        }
        driver.close(false);
        assertEquals("255", modem.get("MAXERR"));
        connect(kind);
        assertEquals("254", modem.get("MAXERR"));
    }
}

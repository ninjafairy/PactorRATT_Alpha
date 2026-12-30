package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemDriver.AbortProgress;
import com.pactorratt.alpha.modem.ModemDriver.AbortWhat;
import com.pactorratt.alpha.modem.ModemDriver.StillSending;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * After a call or an FEC send that failed, an SCS modem is told to stop until it has, and the program isn't told that it
 * has while it may not have. All seven drivers, since each is a copy.
 */
@Execution(ExecutionMode.CONCURRENT)
class ScsStopsTransmittingTest {

    private enum Kind {
        PTC2(new Ptc2Modem(), "A", "PTC-II"),
        PTC2E(new Ptc2eModem(), "C", "PTC-IIe"),
        PTC2EX(new Ptc2exModem(), "D", "PTC-IIex"),
        PTC2PRO(new Ptc2proModem(), "B", "PTC-IIpro"),
        PTC2USB(new Ptc2usbModem(), "E", "PTC-IIusb"),
        PTC3USB(new Ptc3usbModem(), "L", "PTC-IIIusb"),
        DRAGON(new DragonModem(), "H", "P4dragon");

        private final ModemType type;
        private final String letter;
        private final String name;

        Kind(ModemType type, String letter, String name) {
            this.type = type;
            this.letter = letter;
            this.name = name;
        }
    }

    private static final Fec NORMAL = Fec.pactor1(100, 2);

    @TempDir
    Path folder;
    private final RecordingListener heard = new RecordingListener();
    private final RecordingPrompts prompts = new RecordingPrompts(true);
    private SimPtc2 modem;
    private ModemDriver driver;

    private void connect(Kind kind) throws Exception {
        SimAir air = SimAir.pair()[0];
        SimDragon dragon = kind == Kind.DRAGON ? new SimDragon(air) : null;
        modem = dragon != null ? dragon.inside : kind == Kind.PTC2 ? new SimPtc2(air) : new SimPtc2(air).model(kind.letter);
        modem.callTimeoutMs = 120_000;
        TestLink port = dragon != null ? dragon : modem;
        driver = kind.type.driver(new DriverContext(new DebugLog(folder), folder, () -> port, null, note -> {
        }));
        var result = driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), prompts, heard);
        assertTrue(result.connected(), result.message());
        modem.commands.clear();
    }

    @AfterEach
    void close() {
        modem.deafToStop = false;
        driver.close(false);
        assertFalse(modem.onTheAir());
        assertEquals(List.of(), modem.wrong);
    }

    // ---- a call

    @ParameterizedTest
    @EnumSource
    void aFailedCallIsStopped(Kind kind) throws Exception {
        connect(kind);
        modem.deniesCalls = true;
        IOException e = assertThrows(IOException.class, () -> driver.call("N0XXX", false));
        assertFalse(e instanceof StillSending, e.toString());
        assertEquals(List.of("C N0XXX", "#DD"), modem.commands);
        assertFalse(modem.onTheAir());
        Thread.sleep(500);
        assertEquals(List.of(), heard.only("call", "up", "down"));
    }

    @ParameterizedTest
    @EnumSource
    void aFailedCallThatGoesOnCanBeCancelled(Kind kind) throws Exception {
        connect(kind);
        modem.deniesCalls = true;
        modem.deafToStop = true;
        IOException e = assertThrows(IOException.class, () -> driver.call("N0XXX", false));
        assertInstanceOf(StillSending.class, e);
        assertTrue(e.getMessage().startsWith("The " + kind.name + " may still be calling."), e.getMessage());
        assertTrue(modem.onTheAir());
        // A second one doesn't take the way to cancel it away.
        assertEquals("The " + kind.name + " is still busy.",
                assertThrows(StillSending.class, () -> driver.call("N0YYY", false)).getMessage());
        assertEquals("The " + kind.name + " may still be calling.",
                assertThrows(IOException.class, driver::cancelCall).getMessage());
        modem.deafToStop = false;
        driver.cancelCall();
        assertFalse(modem.onTheAir());
        Thread.sleep(500);
        assertEquals(List.of(), heard.only("call", "up", "down"));
    }

    @ParameterizedTest
    @EnumSource
    void theEndOfAFailedCallThatWentOnIsNews(Kind kind) throws Exception {
        connect(kind);
        modem.deniesCalls = true;
        modem.deafToStop = true;
        assertThrows(StillSending.class, () -> driver.call("N0XXX", false));
        assertEquals(List.of(), heard.only("call"));
        modem.giveUp();
        await(() -> heard.only("call").equals(List.of("call failed")));
    }

    /** All five tries of the protocol. */
    @Test
    void aCallWhoseAnswersAreAllLostIsStopped() throws Exception {
        connect(Kind.PTC2);
        modem.silentAbout = "C N0XXX";
        IOException e = assertThrows(IOException.class, () -> driver.call("N0XXX", false));
        assertEquals("The modem stopped answering.", e.getMessage());
        assertFalse(e instanceof StillSending, e.toString());
        assertEquals(List.of("C N0XXX", "#DD"), modem.commands);
        assertFalse(modem.onTheAir());
        assertEquals(List.of(), heard.only("lost", "call"));
    }

    // ---- FEC

    @ParameterizedTest
    @EnumSource
    void failedFecIsStopped(Kind kind) throws Exception {
        connect(kind);
        modem.takesNoText = true;
        IOException e = assertThrows(IOException.class, () -> driver.sendFec("CQ", NORMAL));
        assertFalse(e instanceof StillSending, e.toString());
        assertFalse(modem.onTheAir());
        Thread.sleep(500);
        assertEquals(List.of(), heard.only("fec"));
    }

    @ParameterizedTest
    @EnumSource
    void failedFecThatGoesOnIsToldAndCanBeAborted(Kind kind) throws Exception {
        connect(kind);
        modem.takesNoText = true;
        modem.deafToStop = true;
        IOException e = assertThrows(IOException.class, () -> driver.sendFec("CQ", NORMAL));
        assertInstanceOf(StillSending.class, e);
        assertTrue(e.getMessage().startsWith("The " + kind.name + " may still be sending. Press Abort."), e.getMessage());
        Thread.sleep(500);
        assertTrue(modem.onTheAir());
        assertEquals(List.of(), heard.only("fec"));
        modem.deafToStop = false;
        assertTrue(driver.abort(AbortWhat.FEC, NO_PROGRESS));
        await(() -> heard.only("fec").equals(List.of("fec ended")));
    }

    // ---- disconnecting from it

    @ParameterizedTest
    @EnumSource
    void oneThatGoesOnAfterADisconnectIsTold(Kind kind) throws Exception {
        connect(kind);
        modem.deafToStop = true;
        driver.call("N0XXX", false);
        await(modem::onTheAir);
        List<String> before = List.copyOf(prompts.warnings);
        driver.close(false);
        assertTrue(modem.onTheAir());
        await(() -> prompts.warnings.size() > before.size());
        assertEquals("The " + kind.name + " didn't confirm that it has stopped.\n"
                + "Look at the radio. If it is still transmitting, switch the modem off.", prompts.warnings.getLast());
        modem.giveUp();
        await(() -> !modem.onTheAir());
    }

    @ParameterizedTest
    @EnumSource
    void oneThatStopsAtADisconnectIsNotTold(Kind kind) throws Exception {
        connect(kind);
        driver.call("N0XXX", false);
        await(modem::onTheAir);
        List<String> before = List.copyOf(prompts.warnings);
        driver.close(false);
        assertFalse(modem.onTheAir());
        Thread.sleep(300);
        assertEquals(before, prompts.warnings);
    }

    // ----

    private static final AbortProgress NO_PROGRESS = new AbortProgress() {
        @Override
        public void attempted() {
        }

        @Override
        public void retrying() {
        }
    };

    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 400 && !done.getAsBoolean(); i++) {
            Thread.sleep(25);
        }
        assertTrue(done.getAsBoolean(), "Didn't happen within 10 s");
    }
}

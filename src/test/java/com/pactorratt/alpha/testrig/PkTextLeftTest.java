package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemDriver.AbortProgress;
import com.pactorratt.alpha.modem.ModemDriver.AbortWhat;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.pk900.Pk900Modem;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * When a link breaks, a real PK-232 keeps the text it hasn't sent, and sends it to the next station, or in the next FEC
 * (seen on both, 7.0a and 7.2, 2026-12-28). So the driver empties it. Both drivers, since the PK-900's is a copy.
 */
@Execution(ExecutionMode.CONCURRENT)
class PkTextLeftTest {

    private enum Tnc {
        PK232(new Pk232Modem()), PK900(new Pk900Modem());

        private final ModemType type;

        Tnc(ModemType type) {
            this.type = type;
        }
    }

    /** Far more than goes out before the link breaks. */
    private static final String LONG_TEXT = "for the first station only ".repeat(60);

    @TempDir
    Path folder;
    private final RecordingListener heardByA = new RecordingListener();
    private final RecordingListener heardByB = new RecordingListener();
    private ModemDriver a;
    private ModemDriver b;

    private void connect(Tnc kind) throws Exception {
        SimAir[] air = SimAir.pair();
        a = open(kind, "N0AAA", air[0], heardByA);
        b = open(kind, "N0BBB", air[1], heardByB);
    }

    private ModemDriver open(Tnc kind, String callsign, SimAir air, RecordingListener heard) throws Exception {
        Path own = Files.createDirectories(folder.resolve(callsign));
        Rig.knownFirmware(own);
        SimTnc tnc = kind == Tnc.PK900 ? new SimTnc(air, false, SimTnc.PK900_V7_1) : new SimTnc(air, false);
        ModemDriver driver = kind.type.driver(new DriverContext(new DebugLog(own), own, () -> tnc, null, note -> {
        }));
        var result = driver.open(OwnCalls.onlyPactor(callsign), new OptionValues(), new RecordingPrompts(true), heard);
        assertTrue(result.connected(), result.message());
        return driver;
    }

    @AfterEach
    void close() {
        a.close(false);
        b.close(false);
    }

    private static void await(String what, BooleanSupplier until) throws InterruptedException {
        for (int i = 0; i < 600 && !until.getAsBoolean(); i++) {
            Thread.sleep(25);
        }
        assertTrue(until.getAsBoolean(), what);
    }

    private String textAtB() {
        return heardByB.only("text").stream().map(heard -> heard.substring("text ".length())).collect(Collectors.joining());
    }

    private void link(int which) throws Exception {
        a.call("N0BBB", false);
        await("link " + which, () -> heardByA.only("up").size() == which && heardByB.only("up").size() == which);
    }

    /** B is gone without a word, and A finds out by the timeout. */
    private void breakLink() throws Exception {
        link(1);
        a.sendText(LONG_TEXT);
        await("some of the text", () -> textAtB().contains("first station"));
        assertTrue(b.abort(AbortWhat.LINK, NO_PROGRESS));
        await("the end of the link", () -> heardByA.only("down").size() == 1);
    }

    @ParameterizedTest
    @EnumSource
    void theNextLinkGetsNothingOfTheLast(Tnc kind) throws Exception {
        connect(kind);
        breakLink();
        int before = textAtB().length();
        link(2);
        a.sendText("for the second");
        await("the new text", () -> textAtB().contains("for the second"));
        assertFalse(textAtB().substring(before).contains("first"), textAtB().substring(before));
    }

    /** Called as soon as the link is down, so it may be before the driver has had time to do anything by itself. */
    @ParameterizedTest
    @EnumSource
    void theNextFecHasNothingOfTheLastLink(Tnc kind) throws Exception {
        connect(kind);
        b.setListen(true);
        breakLink();
        int before = textAtB().length();
        a.sendFec("to everyone", Fec.pactor1(100, 2));
        await("the FEC", () -> textAtB().contains("to everyone"));
        assertFalse(textAtB().substring(before).contains("first"), textAtB().substring(before));
    }

    @ParameterizedTest
    @EnumSource
    void textAfterTheLinkIsRefused(Tnc kind) throws Exception {
        connect(kind);
        breakLink();
        IOException e = assertThrows(IOException.class, () -> a.sendText("too late"));
        assertTrue(e.getMessage().contains("The link is over"), e.getMessage());
    }

    private static final AbortProgress NO_PROGRESS = new AbortProgress() {
        @Override
        public void attempted() {
        }

        @Override
        public void retrying() {
        }
    };
}

package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameter.Access;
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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Settings that PactorRATT sets itself, but could do without. Until each was tried on a real modem they are locked. A type
 * made {@code forATry} has them open already, which shows here that the user's value then counts, and that the modem gets
 * its own back whatever the other station did. All seven drivers, since each is a copy.
 */
@Execution(ExecutionMode.CONCURRENT)
class ScsRiskySettingsTest {

    private enum Kind {
        PTC2(Ptc2Modem::new, "A"),
        PTC2E(Ptc2eModem::new, "C"),
        PTC2EX(Ptc2exModem::new, "D"),
        PTC2PRO(Ptc2proModem::new, "B"),
        PTC2USB(Ptc2usbModem::new, "E"),
        PTC3USB(Ptc3usbModem::new, "L"),
        DRAGON(DragonModem::new, "H");

        /** With false as in a build for users, with true for a try. */
        private final Function<Boolean, ModemType> make;
        private final String letter;

        Kind(Function<Boolean, ModemType> make, String letter) {
            this.make = make;
            this.letter = letter;
        }

        /** What waits for a try. The P4dragon's manual doesn't have the others. */
        private Map<String, String> waiting() {
            Map<String, String> all = new LinkedHashMap<>(Map.of("CMSG", "1", "CTEXT", "HELLO DE N0AAA#SECOND LINE", "PDUPLEX", "1",
                    "PDTIMER", "20"));
            if (this != DRAGON) {
                all.putAll(Map.of("HCR", "1", "REMOTE", "1", "BOX", "1"));
            }
            return all;
        }
    }

    @TempDir
    Path folder;
    private final RecordingPrompts prompts = new RecordingPrompts(true);
    private final RecordingListener heard = new RecordingListener();
    private final OptionValues options = new OptionValues();
    private final List<String> log = new CopyOnWriteArrayList<>();
    /** Their own for each test, because the tests run at the same time. */
    private ModemType normal;
    private ModemType forATry;
    private SimPtc2 modem;
    private TestLink port;
    private ModemDriver driver;

    private void modem(Kind kind) {
        normal = kind.make.apply(false);
        forATry = kind.make.apply(true);
        SimAir air = SimAir.pair()[0];
        SimDragon dragon = kind == Kind.DRAGON ? new SimDragon(air) : null;
        modem = dragon != null ? dragon.inside : kind == Kind.PTC2 ? new SimPtc2(air) : new SimPtc2(air).model(kind.letter);
        port = dragon != null ? dragon : modem;
    }

    private void connect(ModemType type) throws Exception {
        DebugLog debugLog = new DebugLog(folder);
        debugLog.copyTo(log::add);
        driver = type.driver(new DriverContext(debugLog, folder, () -> port, null, note -> {
        }));
        var result = driver.open(OwnCalls.onlyPactor("N0AAA"), options, prompts, heard);
        assertTrue(result.connected(), result.message());
    }

    @AfterEach
    void close() {
        if (driver != null) {
            driver.close(false);
        }
        if (modem != null) {
            assertEquals(List.of(), modem.wrong);
        }
        // A connect text can be personal.
        assertEquals(List.of(), log.stream().filter(line -> line.contains("HELLO")).toList());
    }

    private static ModemParameter parameter(ModemParameters parameters, String key) {
        return parameters.all().stream().filter(parameter -> parameter.key().equals(key)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + key));
    }

    /** What the modem has, as its prompt takes it. */
    private Map<String, String> has(Iterable<String> keys) {
        Map<String, String> has = new LinkedHashMap<>();
        keys.forEach(key -> has.put(key, modem.get(key).replace('\r', '#')));
        return has;
    }

    private static void await(String what, BooleanSupplier until) throws InterruptedException {
        for (int i = 0; i < 800 && !until.getAsBoolean(); i++) {
            Thread.sleep(25);
        }
        assertTrue(until.getAsBoolean(), what);
    }

    @ParameterizedTest
    @EnumSource
    void lockedUntilTheyWereTried(Kind kind) throws Exception {
        modem(kind);
        ModemParameters parameters = normal.parameters(folder, options);
        StringBuilder lines = new StringBuilder("[INIT]\n");
        kind.waiting().forEach((key, value) -> {
            ModemParameter waiting = parameter(parameters, key);
            assertEquals(Access.LOCKED, waiting.access(), key);
            assertTrue(waiting.why().startsWith("Nobody has tried another value on a real modem yet."), waiting.why());
            assertThrows(IOException.class, () -> parameters.choose(waiting, value), key);
            lines.append(key).append(" = ").append(value).append('\n');
        });
        // Not by hand either.
        Path init = folder.resolve("modems").resolve(normal.folder()).resolve("init.ini");
        Files.createDirectories(init.getParent());
        Files.writeString(init, lines);
        connect(normal);
        assertEquals("0", modem.get("CMSG"));
        assertEquals("0", modem.get("PDUPLEX"));
        assertEquals("0", modem.get("REMOTE"));
        assertEquals("0", modem.get("BOX"));
        assertEquals("0", modem.get("HCR"));
        assertEquals(1, prompts.warnings.size());
        kind.waiting().keySet().forEach(key -> assertTrue(prompts.warnings.getFirst().contains(key + " = "), prompts.warnings.getFirst()));
    }

    @ParameterizedTest
    @EnumSource
    void theUsersValueCountsAndTheModemGetsItsOwnBack(Kind kind) throws Exception {
        modem(kind);
        Map<String, String> wanted = kind.waiting();
        Map<String, String> own = has(wanted.keySet());
        ModemParameters parameters = forATry.parameters(folder, options);
        for (Map.Entry<String, String> want : wanted.entrySet()) {
            ModemParameter risky = parameter(parameters, want.getKey());
            assertEquals(Access.RISKY, risky.access(), risky.key());
            assertFalse(risky.why().contains("Nobody has tried"), risky.why());
            parameters.choose(risky, want.getValue());
        }
        connect(forATry);
        assertEquals(wanted, has(wanted.keySet()));
        assertEquals(List.of(), prompts.warnings);
        driver.close(false);
        assertEquals(own, has(wanted.keySet()));

        // "Use PactorRATT's".
        for (String key : wanted.keySet()) {
            parameters.choose(parameter(parameters, key), null);
        }
        assertEquals("0", parameters.usual(parameter(parameters, "CMSG")));
        connect(forATry);
        assertEquals("0", modem.get("CMSG"));
        assertEquals("0", modem.get("PDUPLEX"));
        driver.close(false);
        assertEquals(own, has(wanted.keySet()));
    }

    /** Only on the two that have shown that they change these in Hostmode. The others take it at the next connect. */
    @ParameterizedTest
    @EnumSource
    void aChangeWhileConnected(Kind kind) throws Exception {
        modem(kind);
        connect(forATry);
        boolean atOnce = kind == Kind.PTC2 || kind == Kind.PTC2E;
        assertEquals(atOnce, driver.setParameter("CMSG", "1"));
        assertEquals(atOnce ? "1" : "0", modem.get("CMSG"));
        // Whether Hostmode takes these isn't known yet.
        assertFalse(driver.setParameter("CTEXT", "HELLO"));
        assertFalse(driver.setParameter("PDTIMER", "20"));
        // Never the user's to change.
        assertFalse(driver.setParameter("LOCK", "1"));
        assertFalse(driver.setParameter("STATUS", "0"));
        assertEquals(atOnce, driver.setParameter("CMSG", null));
        assertEquals("0", modem.get("CMSG"));
    }

    /** At 1, as in a new modem, an AMTOR call would take it out of Pactor. */
    @ParameterizedTest
    @EnumSource
    void noAmtorCallsWhileConnected(Kind kind) throws Exception {
        modem(kind);
        modem.set("ARX", "1");
        connect(normal);
        assertEquals("0", modem.get("ARX"));
        ModemParameters parameters = normal.parameters(folder, options);
        if (kind != Kind.DRAGON) {
            ModemParameter arx = parameter(parameters, "ARX");
            assertEquals(Access.LOCKED, arx.access());
            assertEquals("0", parameters.usual(arx));
            assertEquals("1", parameters.modems(arx));
            assertNull(parameters.chosen(arx));
        }
        driver.close(false);
        assertEquals("1", modem.get("ARX"));
    }

    /** With REMOTE on, the other station can change CSDELAY. The driver sees nothing of it. */
    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "DRAGON")
    void whatALinkedStationChangedGoesBackToo(Kind kind) throws Exception {
        modem(kind);
        modem.set("CSDELAY", "5");
        ModemParameters parameters = forATry.parameters(folder, options);
        parameters.choose(parameter(parameters, "REMOTE"), "1");
        connect(forATry);
        modem.set("CSDELAY", "9");
        driver.close(false);
        assertEquals("5", modem.get("CSDELAY"));
    }

    @ParameterizedTest
    @EnumSource
    void aRestartIsNoticed(Kind kind) throws Exception {
        modem(kind);
        String own = modem.get("STATUS");
        modem.set("CMSG", "1");
        connect(normal);
        assertEquals("0", modem.get("CMSG"));
        modem.restart();
        await("the restart is told", () -> !heard.only("lost").isEmpty());
        assertTrue(heard.only("lost").getFirst().matches("(?s)lost the \\S+ has restarted\\.\\nConnect again\\."), heard.only("lost").toString());
        assertFalse(driver.isOpen());
        // It still has PactorRATT's settings. The next connect knows its own.
        connect(normal);
        driver.close(false);
        assertEquals("1", modem.get("CMSG"));
        assertEquals(own, modem.get("STATUS"));
    }

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "DRAGON")
    void whoMayHaveRestartedIt(Kind kind) throws Exception {
        modem(kind);
        ModemParameters parameters = forATry.parameters(folder, options);
        parameters.choose(parameter(parameters, "BOX"), "1");
        connect(forATry);
        modem.restart();
        await("the restart is told", () -> !heard.only("lost").isEmpty());
        assertTrue(heard.only("lost").getFirst().contains("The station you were linked with may have done that."), heard.only("lost").toString());
    }

    /** One that is only switched off is told as before. */
    @ParameterizedTest
    @EnumSource
    void switchedOffIsNoRestart(Kind kind) throws Exception {
        modem(kind);
        connect(normal);
        modem.switchOff();
        await("the end is told", () -> !heard.only("lost").isEmpty());
        assertTrue(heard.only("lost").getFirst().startsWith("lost The modem stopped answering."), heard.only("lost").toString());
    }

    @ParameterizedTest
    @EnumSource
    void whatCanBeAConnectText(Kind kind) throws Exception {
        ModemParameters parameters = kind.make.apply(true).parameters(folder, options);
        ModemParameter text = parameter(parameters, "CTEXT");
        assertNull(parameters.problem(text, "A".repeat(249)));
        for (String wrong : List.of("", " ", "#", "## #", "caf\u00e9", "A".repeat(250))) {
            assertEquals("CTEXT must be 1 to 249 characters, without accents and the like.", parameters.problem(text, wrong), wrong);
        }
        // An empty line at the end isn't shown by every terminal mode, so it would look as if the modem hadn't taken it.
        parameters.choose(text, "= Hello = de N0AAA#73# #");
        assertEquals("= Hello = de N0AAA#73", parameters.chosen(text));
    }
}

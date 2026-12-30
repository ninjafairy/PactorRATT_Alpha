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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No link goes to Pactor-III with {@code TONES} at 0, as in a new PTC. So PactorRATT sets 4, unless the user chose
 * something else, and the modem gets its own back. All seven drivers, since each is a copy.
 */
@Execution(ExecutionMode.CONCURRENT)
class ScsTonesTest {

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
    private final RecordingPrompts prompts = new RecordingPrompts(true);
    private SimPtc2 modem;
    private TestLink port;
    private ModemDriver driver;

    /** @param own what the modem itself has */
    private void modem(Kind kind, String own) {
        SimAir air = SimAir.pair()[0];
        SimDragon dragon = kind == Kind.DRAGON ? new SimDragon(air) : null;
        modem = dragon != null ? dragon.inside : kind == Kind.PTC2 ? new SimPtc2(air) : new SimPtc2(air).model(kind.letter);
        port = dragon != null ? dragon : modem;
        modem.set("TONES", own);
    }

    private void connect(Kind kind) throws Exception {
        driver = kind.type.driver(new DriverContext(new DebugLog(folder), folder, () -> port, null, note -> {
        }));
        var result = driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), prompts, new RecordingListener());
        assertTrue(result.connected(), result.message());
    }

    @AfterEach
    void close() {
        driver.close(false);
        assertEquals(List.of(), modem.wrong);
    }

    private ModemParameters parameters(Kind kind) {
        return kind.type.parameters(folder, new OptionValues());
    }

    private static ModemParameter tones(ModemParameters parameters) {
        return parameters.all().stream().filter(parameter -> parameter.key().equals("TONES")).findFirst().orElseThrow();
    }

    @ParameterizedTest
    @EnumSource
    void fourWhileConnectedAndItsOwnAfterwards(Kind kind) throws Exception {
        modem(kind, "0");
        connect(kind);
        assertEquals("4", modem.get("TONES"));
        assertEquals(1500, driver.onAir().centerHz());
        ModemParameters shown = parameters(kind);
        assertEquals("0", shown.modems(tones(shown)));
        assertNull(shown.chosen(tones(shown)));
        assertEquals("4", shown.usual(tones(shown)));
        driver.close(false);
        assertEquals("0", modem.get("TONES"));
    }

    @ParameterizedTest
    @EnumSource
    void theUsersChoiceCounts(Kind kind) throws Exception {
        modem(kind, "0");
        ModemParameters parameters = parameters(kind);
        parameters.choose(tones(parameters), "1");
        connect(kind);
        assertEquals("1", modem.get("TONES"));
        assertEquals(2200, driver.onAir().centerHz());
        // "Use PactorRATT's" in the editor, while connected. Some drivers leave that for the next connect.
        parameters.choose(tones(parameters), null);
        if (driver.setParameter("TONES", null)) {
            assertEquals("4", modem.get("TONES"));
        }
        driver.close(false);
        assertEquals("0", modem.get("TONES"));
        connect(kind);
        assertEquals("4", modem.get("TONES"));
    }

    /** An old firmware may only have 0 to 2. Nothing the user could do about it, so no message. */
    @ParameterizedTest
    @EnumSource
    void aModemThatDoesNotTakeFourKeepsItsOwn(Kind kind) throws Exception {
        modem(kind, "0");
        modem.refused.add("TONES");
        connect(kind);
        assertEquals("0", modem.get("TONES"));
        assertEquals(1300, driver.onAir().centerHz());
        assertEquals(List.of(), prompts.warnings);
    }

    /** As after a power cut: the next connect knows what the modem had. */
    @ParameterizedTest
    @EnumSource
    void itsOwnGoesBackAfterACrash(Kind kind) throws Exception {
        modem(kind, "0");
        connect(kind);
        Path crashed = folder.resolve("crashed");
        Path files = folder.resolve("modems").resolve(kind.type.folder());
        Files.createDirectories(crashed);
        Path restore = files.resolve("settings-backup-restore");
        Files.copy(restore, crashed.resolve("restore"));
        driver.close(false);
        assertEquals("0", modem.get("TONES"));
        // The modem as the crash would have left it, and the file.
        modem.set("TONES", "4");
        Files.copy(crashed.resolve("restore"), restore);
        connect(kind);
        assertEquals("4", modem.get("TONES"));
        driver.close(false);
        assertEquals("0", modem.get("TONES"));
    }
}

package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemOption;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OnAirSignal;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.dragon.DragonModem;
import com.pactorratt.alpha.modem.dxp38.Dxp38Modem;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.pk900.Pk900Modem;
import com.pactorratt.alpha.modem.ptc2.Ptc2Modem;
import com.pactorratt.alpha.modem.ptc2e.Ptc2eModem;
import com.pactorratt.alpha.modem.ptc2ex.Ptc2exModem;
import com.pactorratt.alpha.modem.ptc2pro.Ptc2proModem;
import com.pactorratt.alpha.modem.ptc2usb.Ptc2usbModem;
import com.pactorratt.alpha.modem.ptc3usb.Ptc3usbModem;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What each driver says that its modem puts on the air, by the table in {@code docs/On_Air_Reports_Plan.md}. */
@Execution(ExecutionMode.CONCURRENT)
class OnAirSignalTest {

    /** By the {@code TONES} that the user chose, with MARK 1800 and SPACE 1600 for 2. */
    private static final int[] SCS_CENTERS = {1300, 2200, 1700, 1300, 1500, 1700};

    @TempDir
    Path folder;

    private interface Check {
        void with(ModemDriver driver) throws Exception;
    }

    private void connected(ModemType type, ByteLink to, Path in, Check check) throws Exception {
        Files.createDirectories(in);
        Rig.knownFirmware(in);
        ModemDriver driver = type.driver(new DriverContext(new DebugLog(in), in, () -> to, null, note -> {
        }));
        OptionValues options = new OptionValues();
        setPort(type, options);
        try {
            OpenResult result = driver.open(OwnCalls.onlyPactor("N0AAA"), options, new RecordingPrompts(true), new RecordingListener());
            assertTrue(result.connected(), result.message());
            check.with(driver);
        } finally {
            driver.close(false);
        }
    }

    @SuppressWarnings("unchecked")
    private static void setPort(ModemType type, OptionValues options) {
        type.options().stream().filter(option -> option.key().equals("comPort")).findFirst()
                .ifPresent(option -> options.set((ModemOption<Object>) option, "SIM"));
    }

    private static SimAir air() {
        return SimAir.pair()[0];
    }

    private static SimPtc2 ptc(String letter) {
        return letter == null ? new SimPtc2(air()) : new SimPtc2(air()).model(letter);
    }

    @TestFactory
    List<DynamicTest> scsModems() {
        Map<ModemType, String> types = new LinkedHashMap<>();
        types.put(new Ptc2Modem(), "");
        types.put(new Ptc2eModem(), "C");
        types.put(new Ptc2exModem(), "D");
        types.put(new Ptc2proModem(), "B");
        types.put(new Ptc2usbModem(), "E");
        types.put(new Ptc3usbModem(), "L");
        types.put(new DragonModem(), null);
        List<DynamicTest> tests = new ArrayList<>();
        types.forEach((type, letter) -> {
            for (int tones = 0; tones <= 5; tones++) {
                int set = tones;
                int most = letter == null ? 4 : 3;
                tests.add(DynamicTest.dynamicTest(type.name() + " with TONES " + set, () -> {
                    ByteLink modem;
                    if (letter == null) {
                        SimDragon dragon = new SimDragon(air());
                        dragon.set("MARK", "1800");
                        dragon.set("SPACE", "1600");
                        modem = dragon;
                    } else {
                        SimPtc2 ptc = ptc(letter.isEmpty() ? null : letter).licensed();
                        ptc.set("MARK", "1800");
                        ptc.set("SPACE", "1600");
                        modem = ptc;
                    }
                    Path in = folder.resolve(type.id() + set);
                    Path init = Files.createDirectories(in.resolve("modems").resolve(type.folder())).resolve("init.ini");
                    Files.writeString(init, "[INIT]\nTONES = " + set + "\n");
                    connected(type, modem, in, driver ->
                            assertEquals(new OnAirSignal(SCS_CENTERS[set], set < 3 ? 2 : most), driver.onAir()));
                }));
            }
        });
        return tests;
    }

    /** Without a license, the driver keeps it at Pactor-II. */
    @Test
    void aPtcWithoutALicenseIsLevelTwo() throws Exception {
        SimPtc2 modem = ptc(null);
        modem.set("TONES", "4");
        connected(new Ptc2Modem(), modem, folder, driver -> assertEquals(new OnAirSignal(1500, 2), driver.onAir()));
    }

    @Test
    void aChangeInTheEditorCountsAtOnce() throws Exception {
        SimPtc2 modem = ptc(null).licensed();
        modem.set("TONES", "0");
        connected(new Ptc2Modem(), modem, folder.resolve("a"), driver -> {
            assertEquals(new OnAirSignal(1500, 3), driver.onAir());
            assertTrue(driver.setParameter("TONES", "0"));
            assertEquals(new OnAirSignal(1300, 2), driver.onAir());
            assertTrue(driver.setParameter("TONES", null));
            assertEquals(new OnAirSignal(1500, 3), driver.onAir());
        });
        connected(new Dxp38Modem(), new SimDxp38(air()), folder.resolve("b"), driver -> {
            assertEquals(new OnAirSignal(2200, 1), driver.onAir());
            assertTrue(driver.setParameter("TONES", "1900 2100"));
            assertEquals(new OnAirSignal(2000, 1), driver.onAir());
        });
        connected(new Pk900Modem(), pk900(), folder.resolve("c"), driver -> {
            assertTrue(driver.setParameter("MODEM", "7"));
            assertEquals(new OnAirSignal(1700, 1), driver.onAir());
        });
    }

    @Test
    void pk232IsFixed() throws Exception {
        connected(new Pk232Modem(), new SimTnc(air(), false), folder,
                driver -> assertEquals(new OnAirSignal(2210, 1), driver.onAir()));
    }

    private static SimTnc pk900() {
        return new SimTnc(air(), false, SimTnc.PK900_V7_1);
    }

    @TestFactory
    List<DynamicTest> pk900Modems() {
        Map<Integer, Integer> centers = Map.of(1, 2210, 2, 2210, 3, 2210, 4, 2210, 5, 2338, 6, 2550, 7, 1700, 9, 1700,
                10, 2210, 11, 1700);
        return centers.entrySet().stream().map(e -> DynamicTest.dynamicTest("MODEM " + e.getKey(), () -> {
            SimTnc tnc = pk900();
            // The second number is radio port 2's.
            tnc.settings.set("Mq", "4/12");
            connected(new Pk900Modem(), tnc, folder.resolve("" + e.getKey()), driver -> {
                assertTrue(driver.setParameter("MODEM", "" + e.getKey()));
                assertEquals(new OnAirSignal(e.getValue(), 1), driver.onAir());
            });
        })).toList();
    }

    @Test
    void pk900WithTonesOfTheUsersOwn() throws Exception {
        SimTnc tnc = pk900();
        tnc.settings.set("Mk", "1400");
        tnc.settings.set("Sp", "1600");
        connected(new Pk900Modem(), tnc, folder, driver -> assertEquals(new OnAirSignal(1500, 1), driver.onAir()));
    }
}

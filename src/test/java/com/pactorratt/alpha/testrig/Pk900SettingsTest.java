package com.pactorratt.alpha.testrig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameter.Access;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.SettingsVisit.Difference;
import com.pactorratt.alpha.modem.pk900.Pk900Modem;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** The PK-900's own settings: what the user wants instead while connected, and getting the TNC's own back. */
@Execution(ExecutionMode.CONCURRENT)
class Pk900SettingsTest {

    private static final String FILES = "modems/PK-900/";
    private static final String RESTORE = FILES + "settings-backup-restore";
    private static final int[] MARCH_1993 = {0x93, 0x03, 0x01, 0xE3};

    @TempDir
    Path folder;

    private final Pk900Modem type = new Pk900Modem();
    private final OptionValues options = new OptionValues();
    private final RecordingPrompts prompts = new RecordingPrompts(false);
    private final RecordingListener heard = new RecordingListener();
    private SimTnc tnc = new SimTnc(SimAir.pair()[0], false, SimTnc.PK900_V7_1);
    private ModemDriver driver;

    @BeforeEach
    void knownFirmware() throws Exception {
        Rig.knownFirmware(folder);
        options.set(Pk900Modem.PORT.port, "SIM");
        used(tnc);
    }

    /** As one that was used with another program. */
    private static SimTnc used(SimTnc tnc) {
        tnc.settings.set("ML", "N0CALL/N0CALL-2");
        tnc.settings.set("Mf", "N0CALL");
        return tnc;
    }

    @AfterEach
    void close() {
        if (driver != null) {
            driver.close(false);
        }
    }

    private DriverContext context() {
        return new DriverContext(new DebugLog(folder), folder, () -> tnc, null, note -> {
        });
    }

    private OpenResult open() throws InterruptedException {
        return open("N0AAA");
    }

    private OpenResult open(String callsign) throws InterruptedException {
        return open(OwnCalls.onlyPactor(callsign));
    }

    private OpenResult open(OwnCalls own) throws InterruptedException {
        driver = type.driver(context());
        return driver.open(own, options, prompts, heard);
    }

    /** What the TNC has now, but with the callsign of {@link #open()}. That one stays. */
    private Map<String, String> ownWithTheCallsign() {
        Map<String, String> own = tnc.settings.all();
        own.put("Mf", "N0AAA");
        return own;
    }

    private void init(String settings, String commands) throws Exception {
        Files.createDirectories(folder.resolve(FILES));
        Files.writeString(folder.resolve(FILES + "init.ini"), "[INIT]\n" + settings + "\n[COMMANDS]\n" + commands + "\n");
    }

    private String file(String name) throws Exception {
        return Files.readString(folder.resolve(FILES + name)).replace("\r\n", "\n");
    }

    private ModemParameters parameters() {
        return type.parameters(folder, options);
    }

    private ModemParameter parameter(String key) {
        return parameters().all().stream().filter(p -> p.key().equals(key)).findFirst().orElseThrow();
    }

    // ---- a connection

    @Test
    void theTncGetsItsOwnSettingsBack() throws Exception {
        init("ADELAY = 6\nPT200 = OFF\nUCMD 0 = 5\nUCMD 3 = 10\nAAB = DE N0AAA\nUBIT 17 = on\nERRCHAR = $2A\nPTROUND = ON\n"
                + "AUDELAY = 5\nMODEM = 10\nMARK = 2100\nSPACE = 2300\nSQUELCH = ON\nUBIT 0 = OFF",
                "");
        Map<String, String> own = ownWithTheCallsign();
        assertTrue(open().connected());
        for (String[] now : new String[][] {{"AD", "6"}, {"PB", "N"}, {"UC0", "5"}, {"UC1", "6"}, {"UC3", "10"},
                {"AU", "DE N0AAA"}, {"UB17", "Y"}, {"ER", "$2A"}, {"Pr", "Y"}, {"ML", "N0CALL/N0CALL-2"}, {"RA", "1/0"}, {"Mf", "N0AAA"}, {"AA", "80"},
                {"HP", "N"}, {"UB10", "Y"}, {"AQ", "5/2"}, {"Mq", "10/4"}, {"Mk", "2100"}, {"Sp", "2300"}, {"SQ", "Y/N"},
                {"UB0", "N"}}) {
            assertEquals(now[1], tnc.settings.get(now[0]), now[0]);
        }
        assertEquals(List.of(), prompts.warnings);
        assertTrue(file("settings-backup-restore").contains("[CHANGED BY PACTORRATT]"));
        driver.close(false);
        assertEquals(own, tnc.settings.all());
        assertFalse(Files.exists(folder.resolve(RESTORE)));
    }

    /** The manual recommends it for all Pactor. Radio port 2 keeps its own. */
    @Test
    void modemFourWhileConnectedAndItsOwnAfterwards() throws Exception {
        tnc.settings.set("Mq", "10/7");
        init("", "");
        assertTrue(open().connected());
        assertEquals("4/7", tnc.settings.get("Mq"));
        assertEquals(2210, driver.onAir().centerHz());
        assertEquals("4", parameters().usual(parameter("MODEM")));
        assertEquals("10", parameters().modems(parameter("MODEM")));
        assertNull(parameters().chosen(parameter("MODEM")));
        assertNull(parameters().usual(parameter("MARK")));
        driver.close(false);
        assertEquals("10/7", tnc.settings.get("Mq"));
        assertFalse(Files.exists(folder.resolve(RESTORE)));
    }

    @Test
    void theUsersModemCounts() throws Exception {
        tnc.settings.set("Mq", "10/7");
        parameters().choose(parameter("MODEM"), "2");
        assertTrue(open().connected());
        assertEquals("2/7", tnc.settings.get("Mq"));
        // "Use PactorRATT's" in the editor.
        parameters().choose(parameter("MODEM"), null);
        assertTrue(driver.setParameter("MODEM", null));
        assertEquals("4/7", tnc.settings.get("Mq"));
        assertTrue(driver.setParameter("MODEM", "7"));
        assertEquals("7/7", tnc.settings.get("Mq"));
        driver.close(false);
        assertEquals("10/7", tnc.settings.get("Mq"));
        assertTrue(open().connected());
        assertEquals("4/7", tnc.settings.get("Mq"));
    }

    /** Nothing the user could do about it, so no message, unless it was the user's wish. */
    @Test
    void aTncThatDoesNotTakeModemFourKeepsItsOwn() throws Exception {
        tnc.settings.set("Mq", "2/7");
        tnc.settings.stuck.add("Mq");
        assertTrue(open().connected());
        assertEquals("2/7", tnc.settings.get("Mq"));
        assertEquals(List.of(), prompts.warnings);
        assertThrows(IOException.class, () -> driver.setParameter("MODEM", null));
        driver.close(false);
        parameters().choose(parameter("MODEM"), "4");
        assertTrue(open().connected());
        assertEquals(1, prompts.warnings.size(), prompts.warnings.toString());
        assertTrue(prompts.warnings.getFirst().contains("MODEM = 4: the modem didn't take it, and has 2/7."),
                prompts.warnings.getFirst());
    }

    @Test
    void itsOwnModemGoesBackAfterACrash() throws Exception {
        tnc.settings.set("Mq", "10/7");
        assertTrue(open().connected());
        tnc.close();
        for (int i = 0; i < 100 && heard.events.stream().noneMatch(event -> event.startsWith("lost")); i++) {
            Thread.sleep(50);
        }
        driver.close(false);
        assertEquals("4/7", tnc.settings.get("Mq"));
        assertTrue(open().connected());
        assertEquals("4/7", tnc.settings.get("Mq"));
        assertEquals("10", parameters().modems(parameter("MODEM")));
        driver.close(false);
        assertEquals("10/7", tnc.settings.get("Mq"));
        assertFalse(Files.exists(folder.resolve(RESTORE)));
    }

    /** They stay in the TNC, also after a crash. */
    @Test
    void bothCallsignsAreSetAndStay() throws Exception {
        assertEquals("N0AAA/P", open(new OwnCalls("n0aaa/n0aaa-7", "n0aaa/p")).callsign());
        assertEquals("N0AAA/N0AAA-7", tnc.settings.get("ML"));
        assertEquals("N0AAA/P", tnc.settings.get("Mf"));
        // Before the rest, so a connect that stops halfway has them too.
        assertEquals(List.of("MLN0AAA/N0AAA-7", "MfN0AAA/P"), tnc.settings.changes.subList(0, 2));
        String toPutBack = file("settings-backup-restore").split("\\[CHANGED BY PACTORRATT]")[1];
        assertFalse(toPutBack.contains("CALL"), toPutBack);
        // The backup has the ones from before.
        assertTrue(file("settings-backup.1").contains("MYCALL = N0CALL/N0CALL-2\nMYPTCALL = N0CALL\n"), file("settings-backup.1"));
        driver.close(false);
        assertEquals("N0AAA/N0AAA-7", tnc.settings.get("ML"));
        assertEquals("N0AAA/P", tnc.settings.get("Mf"));
        tnc.settings.changes.clear();
        assertTrue(open(new OwnCalls("N0AAA/N0AAA-7", "N0AAA/P")).connected());
        assertTrue(tnc.settings.changes.stream().noneMatch(change -> change.startsWith("M")), tnc.settings.changes.toString());
        assertEquals(List.of(), prompts.warnings);
    }

    /** Radio port 2 keeps its own. */
    @Test
    void oneCallsignIsForRadioPortOne() throws Exception {
        assertTrue(open(new OwnCalls("N0AAA-7", "N0AAA")).connected());
        assertEquals("N0AAA-7/N0CALL-2", tnc.settings.get("ML"));
        driver.close(false);
        assertEquals("N0AAA-7/N0CALL-2", tnc.settings.get("ML"));
        assertEquals(List.of(), prompts.warnings);
    }

    /** Nothing in Pactor needs it. */
    @Test
    void withoutACallsignForPacketTheTncKeepsItsOwn() throws Exception {
        assertEquals("K6RFK/ZL", open("K6RFK/ZL").callsign());
        assertEquals("K6RFK/ZL", tnc.settings.get("Mf"));
        assertEquals("N0CALL/N0CALL-2", tnc.settings.get("ML"));
        assertEquals(List.of(), prompts.warnings);
    }

    /** It is the same without it, so it isn't sent again at each connect. */
    @Test
    void anSsidOfZeroIsLeftOut() throws Exception {
        assertTrue(open(new OwnCalls("N0AAA-0/N0AAA-1", "N0AAA")).connected());
        assertEquals("N0AAA/N0AAA-1", tnc.settings.get("ML"));
        driver.close(false);
        tnc.settings.changes.clear();
        assertTrue(open(new OwnCalls("N0AAA/N0AAA-1", "N0AAA")).connected());
        assertTrue(tnc.settings.changes.stream().noneMatch(change -> change.startsWith("ML")), tnc.settings.changes.toString());
        assertEquals(List.of(), prompts.warnings);
    }

    /** As when it is the same as MYMAIL. Pactor works without it. */
    @Test
    void aCallsignThatTheTncRefusesIsNamed() throws Exception {
        tnc.settings.stuck.add("ML");
        assertTrue(open(new OwnCalls("N0AAA/N0AAA", "N0AAA")).connected());
        assertEquals("N0AAA", tnc.settings.get("Mf"));
        assertEquals(1, prompts.warnings.size(), prompts.warnings.toString());
        assertTrue(prompts.warnings.getFirst().contains("didn't take N0AAA/N0AAA as its MYCALL, and has N0CALL/N0CALL-2."),
                prompts.warnings.getFirst());
    }

    @Test
    void aPactorCallsignThatTheTncRefusesIsNamed() throws Exception {
        tnc.settings.stuck.add("Mf");
        assertEquals("N0CALL", open().callsign());
        assertEquals(1, prompts.warnings.size(), prompts.warnings.toString());
        assertTrue(prompts.warnings.getFirst().contains("didn't take N0AAA as its MYPTCALL, and has N0CALL."), prompts.warnings.getFirst());
    }

    /** In {@code MYCALL}, {@code ZL} would be the callsign of radio port 2. */
    @Test
    void callsignsThatBreakTheRulesStopTheConnect() throws Exception {
        for (OwnCalls wrong : List.of(OwnCalls.onlyPactor("WX2BBB/QRP"), new OwnCalls("K6RFK/ZL", "K6RFK/ZL"),
                new OwnCalls("N0AAA/N0AAA/N0AAA", "N0AAA"), new OwnCalls("N0AAA/N0AAA-16", "N0AAA"))) {
            OpenResult result = open(wrong);
            assertEquals(OpenResult.Outcome.FAILED, result.outcome(), wrong.toString());
            assertTrue(result.message().contains("PK-900"), result.message());
            assertFalse(tnc.isOpen());
        }
        assertEquals(List.of(), tnc.settings.changes);
        assertEquals(List.of(), prompts.warnings);
    }

    @Test
    void aStationWithACallsignThatIsTooLongIsNotCalled() throws Exception {
        assertTrue(open().connected());
        IOException refused = assertThrows(IOException.class, () -> driver.call("WX2BBB/QRP", false));
        assertTrue(refused.getMessage().contains("at most 8 characters"), refused.getMessage());
        driver.call("KJ7RBS/P", true);
        driver.cancelCall();
    }

    /** The TNC shows that as "none", and would take the word for a callsign. */
    @Test
    void aTncWithoutAPactorCallsignGetsOne() throws Exception {
        tnc.settings.set("Mf", "");
        assertEquals("N0AAA", open().callsign());
        driver.close(false);
        assertEquals("N0AAA", tnc.settings.get("Mf"));
        assertFalse(Files.exists(folder.resolve(RESTORE)));
    }

    /** Test builds up to on-air-test3 left it like that. */
    @Test
    void theWordNoneAsACallsignGoes() throws Exception {
        tnc.settings.set("Mf", "NONE");
        assertEquals("N0CALL", open("").callsign());
        driver.close(false);
        assertEquals("N0AAA", open().callsign());
        driver.close(false);
        assertEquals("N0AAA", tnc.settings.get("Mf"));
    }

    /** Without a callsign in the settings, the TNC's own shows. */
    @Test
    void theTncsOwnCallsignShowsWhenNoneIsSet() throws Exception {
        tnc.settings.set("Mf", "");
        assertEquals("N0CALL", open("").callsign());
        driver.close(false);
        tnc.settings.set("Mf", "N0BBB/P");
        assertEquals("N0BBB/P", open("").callsign());
    }

    /** Only what isn't right already is set. The callsign is set first, and stays. */
    @Test
    void theSecondConnectChangesOnlyWhatItHasTo() throws Exception {
        init("PT200 = ON\nPTHUFF = 0", "");
        assertTrue(open().connected());
        assertEquals(List.of("MfN0AAA", "HPN", "RA1/0", "AA80", "UB10 Y"), tnc.settings.changes);
        tnc.settings.changes.clear();
        driver.close(false);
        assertEquals(List.of("RA1/2", "AA0", "UB10 N", "HPY"), tnc.settings.changes);
    }

    /** What another program changed is what the program needs, and that program finds it again. */
    @Test
    void whatTheProgramNeedsIsSetAndPutBack() throws Exception {
        for (String[] other : new String[][] {{"RE", "$05"}, {"PV", "$1B"}, {"CW", "$07"}, {"EA", "Y"}, {"WO", "Y"},
                {"TR", "Y"}, {"WI", "Y"}, {"Ar", "Y"}, {"UB11", "N"}, {"HR", "$03"}, {"TM", "$15"}, {"CL", "$19"}}) {
            tnc.settings.set(other[0], other[1]);
        }
        Map<String, String> own = ownWithTheCallsign();
        assertTrue(open().connected());
        for (String[] now : new String[][] {{"RE", "$04"}, {"PV", "$1A"}, {"CW", "$06"}, {"EA", "N"}, {"WO", "N"},
                {"TR", "N"}, {"WI", "N"}, {"Ar", "N"}, {"UB11", "Y"}, {"HR", "$02"}, {"TM", "$14"}, {"CL", "$18"}}) {
            assertEquals(now[1], tnc.settings.get(now[0]), now[0]);
        }
        driver.close(true);
        assertEquals(own, tnc.settings.all());
    }

    @Test
    void afterACrashTheNextConnectPutsThemBackFirst() throws Exception {
        init("ADELAY = 6\nPT200 = OFF", "");
        Map<String, String> own = ownWithTheCallsign();
        assertTrue(open().connected());
        tnc.close();
        for (int i = 0; i < 100 && heard.events.stream().noneMatch(event -> event.startsWith("lost")); i++) {
            Thread.sleep(50);
        }
        driver.close(false);
        assertEquals("6", tnc.settings.get("AD"));
        assertTrue(Files.exists(folder.resolve(RESTORE)));

        // Not wanted any more, so only what the crash left behind tells what the TNC's own was.
        init("", "");
        assertTrue(open().connected());
        assertEquals("4", tnc.settings.get("AD"));
        assertEquals("Y", tnc.settings.get("PB"));
        assertTrue(file("settings-backup.1").contains("ADELAY = 4\n"), file("settings-backup.1"));
        driver.close(false);
        assertEquals(own, tnc.settings.all());
        assertFalse(Files.exists(folder.resolve(RESTORE)));
    }

    /** Cut short while it reads, while it sets the first, and near the end. */
    @Test
    void cancellingAConnectPutsEverythingBack() throws Exception {
        init("ADELAY = 6\nPT200 = OFF", "MP 25");
        Map<String, String> own = tnc.settings.all();
        for (String at : List.of("OAT", "OHPN", "OPBN", "OUB10 Y", "OPt")) {
            AtomicBoolean cancelled = new AtomicBoolean();
            tnc.addByteListener((transmit, data, offset, length) -> {
                if (transmit && new String(data, StandardCharsets.ISO_8859_1).contains(at)
                        && cancelled.compareAndSet(false, true)) {
                    Thread.currentThread().interrupt();
                }
            });
            assertThrows(InterruptedException.class, this::open, at);
            if (!at.equals("OAT")) {
                // Set by then, and it stays.
                own.put("Mf", "N0AAA");
            }
            assertEquals(own, tnc.settings.all(), at);
            assertFalse(tnc.isOpen(), at);
            assertFalse(Files.exists(folder.resolve(RESTORE)), at);
        }
    }

    @Test
    void whatTheTncDoesNotTakeIsNamed() throws Exception {
        tnc.settings.stuck.add("AD");
        init("ADELAY = 6\nADELAY2 = 3\nPTHUFF = 7\nRECEIVE = $05\nnonsense\nAUDELAY = 5", "");
        assertTrue(open().connected());
        String said = String.join("\n", prompts.warnings);
        assertTrue(said.contains("ADELAY = 6: the modem didn't take it, and has 4."), said);
        assertTrue(said.contains("ADELAY2 = 3: PactorRATT has no setting with that name."), said);
        assertTrue(said.contains("PTHUFF = 7: must be 0 to 1."), said);
        assertTrue(said.contains("RECEIVE = $05: "), said);
        assertTrue(said.contains("nonsense: is not a setting"), said);
        assertEquals("5/2", tnc.settings.get("AQ"));
        driver.close(false);
        assertFalse(Files.exists(folder.resolve(RESTORE)));
    }

    /** Also not by hand in the file. The reason is the one that the editor gives. */
    @Test
    void whatIsLockedStaysLocked() throws Exception {
        List<ModemParameter> locked = parameters().all().stream().filter(p -> p.access() == Access.LOCKED).toList();
        assertTrue(locked.size() > 10, locked.toString());
        StringBuilder lines = new StringBuilder();
        for (ModemParameter one : locked) {
            assertNotEquals(null, parameters().usual(one), one.key());
            assertThrows(IOException.class, () -> parameters().choose(one, "ON"), one.key());
            lines.append(one.key()).append(" = ON\n");
        }
        init(lines + "PTHUFF = 2", "");
        assertTrue(open().connected());
        String said = String.join("\n", prompts.warnings);
        for (ModemParameter one : locked) {
            assertTrue(said.contains(one.key() + " = ON: " + one.why()), one.key() + " in " + said);
            assertFalse(driver.setParameter(one.key(), "ON"), one.key());
        }
        // Reserved, in the manual.
        assertTrue(said.contains("PTHUFF = 2: must be 0 to 1."), said);
        for (String[] now : new String[][] {{"HP", "N"}, {"EA", "N"}, {"TR", "N"}, {"WI", "N"}, {"UB10", "Y"}, {"RE", "$04"}, {"PV", "$1A"}, {"RA", "1/0"}}) {
            assertEquals(now[1], tnc.settings.get(now[0]), now[0]);
        }
    }

    /** What the user can change only after unlocking it, and what is set in other windows. */
    @Test
    void whichOnesAreRisky() throws Exception {
        assertEquals(List.of("MODEM", "MARK", "SPACE", "UBIT 17", "SQUELCH", "UBIT 0"), keys(Access.RISKY));
        assertEquals(List.of("MYPTCALL", "MYCALL", "ACRDISP"), keys(Access.ELSEWHERE));
        // They still count at once, and go back.
        assertTrue(open().connected());
        assertTrue(driver.setParameter("UBIT 17", "ON"));
        assertEquals("Y", tnc.settings.get("UB17"));
        driver.close(false);
        assertEquals("N", tnc.settings.get("UB17"));
    }

    private List<String> keys(Access access) {
        return parameters().all().stream().filter(p -> p.access() == access).map(ModemParameter::key).toList();
    }

    // ---- the firmware

    /** March 1993, without what December added. */
    @Test
    void oldFirmwareIsNotAskedForWhatItDoesNotHave() throws Exception {
        tnc = used(new SimTnc(SimAir.pair()[0], false, MARCH_1993).withoutGateway());
        assertTrue(parameters().all().stream().anyMatch(p -> p.key().equals("PTROUND")), "nobody was connected yet");
        init("PTROUND = ON", "");
        Map<String, String> own = ownWithTheCallsign();
        assertTrue(open().connected());
        assertEquals(1, prompts.warnings.size());
        assertTrue(prompts.warnings.getFirst().contains("PTROUND = ON: this modem's firmware doesn't have it."),
                prompts.warnings.getFirst());
        assertTrue(parameters().all().stream().noneMatch(p -> p.key().equals("PTROUND") || p.key().equals("ARXTOR")));
        driver.close(false);
        assertEquals(own, tnc.settings.all());
    }

    /** It has the same date as the one with Pactor. */
    @Test
    void theFirmwareWithoutPactorIsRefusedAndLeftAlone() throws Exception {
        tnc = new SimTnc(SimAir.pair()[0], false, MARCH_1993).withoutPactor();
        OpenResult result = open();
        assertEquals(OpenResult.Outcome.REFUSED, result.outcome());
        assertTrue(result.message().contains("no Pactor"), result.message());
        driver.close(false);
        assertEquals(List.of(), tnc.settings.changes);
        assertFalse(Files.exists(folder.resolve(FILES + "settings-backup.1")));
    }

    @Test
    void anotherTncIsNamed() throws Exception {
        tnc = new SimTnc(SimAir.pair()[0], false);
        OpenResult result = open();
        assertEquals(OpenResult.Outcome.REFUSED, result.outcome());
        assertTrue(result.message().contains("Pick PK-232"), result.message());
        assertEquals(List.of(), tnc.settings.changes);
        tnc = new SimTnc(SimAir.pair()[0], false, SimTnc.PK900_V7_1);
        driver = new com.pactorratt.alpha.modem.pk232.Pk232Modem().driver(context());
        result = driver.open(OwnCalls.onlyPactor("N0AAA"), options, prompts, heard);
        assertEquals(OpenResult.Outcome.REFUSED, result.outcome());
        assertTrue(result.message().contains("Pick PK-900"), result.message());
        assertEquals(List.of(), tnc.settings.changes);
    }

    // ---- the user's own commands

    @Test
    void whatAMacroOrACommandChangesGoesBackToo() throws Exception {
        init("", "AD 7\nUB 9 N");
        Map<String, String> own = ownWithTheCallsign();
        assertTrue(open().connected());
        assertEquals("7", tnc.settings.get("AD"));
        assertEquals("N", tnc.settings.get("UB9"));
        driver.macroCommand("AO 30");
        driver.sendTyped(List.of("UC", "2 7"));
        // Turned off by hand, though the program needs it.
        driver.macroCommand("UB10 N");
        assertEquals("7", tnc.settings.get("UC2"));
        driver.close(false);
        assertEquals(own, tnc.settings.all());
        assertFalse(Files.exists(folder.resolve(RESTORE)));
    }

    /** Once, when the new file is made. The old one stays, and isn't used any more. */
    @Test
    void theLinesOfTheOldFileAreTakenOver() throws Exception {
        String old = "# mine\r\n[INIT]\r\nUB 10 Y\r\nAD 7\r\nMP 25\r\n[OTHER]\r\nAD 8\r\n";
        Files.writeString(folder.resolve("config.ini"), old);
        type.prepareFiles(folder);
        String made = file("init.ini");
        assertTrue(made.endsWith("[COMMANDS]\nAD 7\nMP 25\n"), made);
        assertTrue(made.contains("[INIT]\nPT200 = ON\nPTHUFF = 1\n"), made);
        assertEquals(old, Files.readString(folder.resolve("config.ini")));
        type.prepareFiles(folder);
        assertEquals(made, file("init.ini"));
    }

    @Test
    void aCommandTheTncRefusesStopsTheConnect() throws Exception {
        init("", "XQ 1");
        Map<String, String> own = ownWithTheCallsign();
        OpenResult result = open();
        assertFalse(result.connected());
        assertTrue(result.message().contains("Your command failed: XQ1"), result.message());
        driver.close(false);
        assertEquals(own, tnc.settings.all());
    }

    // ---- the editor

    @Test
    void aChangeCountsAtOnce() throws Exception {
        init("", "");
        assertTrue(open().connected());
        parameters().choose(parameter("UCMD 1"), "8");
        assertTrue(driver.setParameter("UCMD 1", "8"));
        assertEquals("8", tnc.settings.get("UC1"));
        assertEquals("8", parameters().chosen(parameter("UCMD 1")));
        assertEquals("6", parameters().modems(parameter("UCMD 1")));
        assertTrue(driver.setParameter("UCMD 1", null));
        assertEquals("6", tnc.settings.get("UC1"));
        // Each radio port has its own, and only the first is changed.
        parameters().choose(parameter("AUDELAY"), "4");
        assertTrue(driver.setParameter("AUDELAY", "4"));
        assertEquals("4/2", tnc.settings.get("AQ"));
        assertEquals("2", parameters().modems(parameter("AUDELAY")));
        assertTrue(driver.setParameter("AUDELAY", null));
        assertEquals("2/2", tnc.settings.get("AQ"));
        assertTrue(driver.setParameter("ARQTMO", "30"));
        assertEquals(30, type.noAnswerSeconds());
        assertFalse(driver.setParameter("RECEIVE", "$05"));
        // During a call it waits for the next connect.
        driver.call("N0ZZZ", false);
        assertFalse(driver.setParameter("ADELAY", "7"));
        assertEquals("4", tnc.settings.get("AD"));
        driver.cancelCall();
    }

    @Test
    void theEditorShowsThemByFirmware() throws Exception {
        List<String> groups = parameters().all().stream().map(ModemParameter::group).distinct().toList();
        assertTrue(groups.getFirst().startsWith("First Pactor firmware "), groups.toString());
        assertTrue(groups.get(groups.size() - 2).startsWith("Added in the Gateway firmware"), groups.toString());
        assertEquals("Locked, or set in another window", groups.getLast());
        for (ModemParameter shown : parameters().all()) {
            assertFalse(shown.manual().isEmpty(), shown.key());
            if (shown.changeable()) {
                // The tones are those of the modem that is picked.
                assertNull(shown.factory().isEmpty() && !shown.key().equals("AAB") ? null
                        : parameters().problem(shown, shown.factory()), shown.key());
            }
        }
        assertNull(parameters().modems(parameter("ADELAY")));
        parameters().choose(parameter("AAB"), "DE N0AAA");
        parameters().choose(parameter("PT200"), "OFF");
        assertTrue(file("init.ini").contains("[INIT]\nPT200 = OFF\nPTHUFF = 1\nAAB = DE N0AAA\n"), file("init.ini"));
        parameters().choose(parameter("PT200"), null);
        assertNull(parameters().chosen(parameter("PT200")));
        assertTrue(file("init.ini").contains("[COMMANDS]"));
        assertNotEquals(null, parameters().problem(parameter("ADELAY"), "10"));
        assertNotEquals(null, parameters().problem(parameter("AAB"), "x".repeat(25)));
    }

    /** Its battery ran out. */
    @Test
    void afterAResetTheBackupGoesBack() throws Exception {
        tnc.settings.set("AD", "7");
        tnc.settings.set("UC3", "20");
        tnc.settings.set("AU", "HELLO");
        Map<String, String> own = tnc.settings.all();
        assertTrue(open().connected());
        driver.close(false);
        Map<String, String> factory = SimSettings.ofAPk900().all();
        factory.forEach(tnc.settings::set);

        try (SettingsVisit visit = type.visitSettings(context(), options, prompts)) {
            assertTrue(visit.modem().contains("v7.1"), visit.modem());
            List<Difference> found = visit.differences(parameters().backups().getFirst());
            assertEquals(List.of("MYCALL", "MYPTCALL", "ADELAY", "UCMD 3", "AAB"), found.stream().map(Difference::key).toList());
            assertEquals(List.of(), visit.restore(found));
            assertEquals(List.of(), visit.differences(parameters().backups().getLast()));
        }
        assertEquals(own, tnc.settings.all());
        assertFalse(tnc.isOpen());
        assertEquals(2, parameters().backups().size());
        assertFalse(Files.exists(folder.resolve(RESTORE)));
    }
}

package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.Fec.Cycle;
import com.pactorratt.alpha.modem.FecMode;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemDriver.AbortWhat;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.SettingsBackup;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.SettingsVisit.Difference;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.ptc2ex.Ptc2exModem;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.PortSettings;
import com.pactorratt.alpha.testrig.SimPtc2.Fault;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The PTC-IIex driver with a simulated modem, which acts as a PTC-II and a PTC-IIe did ({@link SimPtc2}). Nobody has
 * tried a real PTC-IIex.
 */
@Execution(ExecutionMode.CONCURRENT)
class Ptc2exDriverTest {

    private static final String FILES = "modems/PTC-IIex/";
    private static final String RESTORE_FILE = FILES + "settings-backup-restore";
    private static final Fec NORMAL = Fec.pactor1(100, 2);

    @TempDir
    Path folder;
    private final SimAir[] air = SimAir.pair();
    private final SimPtc2 modem = new SimPtc2(air[0]).model("D");

    {
        // What the driver would set, and what both real ones here have. ScsTonesTest is about the others.
        modem.set("TONES", "4");
    }
    private final Ptc2exModem type = new Ptc2exModem();
    private final OptionValues options = new OptionValues();
    private final RecordingListener heard = new RecordingListener();
    private final RecordingPrompts prompts = new RecordingPrompts(false);
    /** What the driver wrote for whoever reads the log. */
    private final List<String> notes = new CopyOnWriteArrayList<>();
    /** Cancels the connect right after the note that starts like this. */
    private volatile String cancelAfter;
    private final List<ModemDriver> drivers = new ArrayList<>();
    private ModemDriver driver;

    @AfterEach
    void nothingWasDoneThatMustNotBe() {
        drivers.forEach(d -> d.close(false));
        assertEquals(List.of(), modem.wrong);
    }

    private ModemDriver driver(ByteLink to, Path folder) {
        DebugLog log = new DebugLog(folder);
        log.copyTo(note -> {
            notes.add(note);
            if (cancelAfter != null && note.startsWith(cancelAfter)) {
                cancelAfter = null;
                Thread.currentThread().interrupt();
            }
        });
        ModemDriver made = type.driver(new DriverContext(log, folder, () -> to, null, note -> {
        }));
        drivers.add(made);
        return made;
    }

    private OpenResult open() throws InterruptedException {
        return open(modem);
    }

    private OpenResult open(ByteLink to) throws InterruptedException {
        driver = driver(to, folder);
        return driver.open(OwnCalls.onlyPactor("n0aaa"), options, prompts, heard);
    }

    private static void await(String what, BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 400; i++) {
            if (done.getAsBoolean()) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Not in time: " + what);
    }

    /** What was sent since the last call, without the connect. */
    private List<String> sent() {
        List<String> sent = List.copyOf(modem.commands);
        modem.commands.clear();
        return sent;
    }

    // ---- connecting

    /** The manual has the settings only there, and Hostmode doesn't say whether it took one. */
    @Test
    void readsSetsAndChecksEverythingAtThePrompt() throws Exception {
        Map<String, String> own = modem.settings();
        assertEquals(OpenResult.connected("PTC-IIex 4.0", "N0AAA"), open());
        assertTrue(modem.isInHostmode());
        assertEquals("", modem.typed.getFirst());
        // Only what isn't right already: Box and REMote are off, and there are no levels of the user's.
        assertEquals(List.of("LISTEN", "LISTEN 0", "LISTEN"), modem.typed.subList(1, 4));
        assertEquals(List.of("MYCALL N0AAA", "MYCALL", "CMSG 0", "CMSG", "JHOST4"),
                modem.typed.subList(1 + 3 + 64, modem.typed.size()));
        assertEquals(List.of("PT", "I"), sent());
        assertEquals("""
                LISTEN = 0
                MYCALL = N0AAA
                CMSG = 0
                """, saved());
        assertTrue(notes.contains("Set CMSG to 0, and it has that"), notes.toString());
        assertEquals(List.of(), prompts.said);
        assertEquals(15, type.modemsOwn(Ptc2exModem.PSK_LEVEL));
        assertEquals(200, type.modemsOwn(Ptc2exModem.FSK_LEVEL));
        assertEquals(44, type.noAnswerSeconds());

        modem.typed.clear();
        driver.close(false);
        assertFalse(modem.isInHostmode());
        assertFalse(modem.isOpen());
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        assertEquals(List.of("JHOST0"), sent());
        assertTrue(notes.contains("After Hostmode, CMSG is 0, as it was set"), notes.toString());
        // What they are after Hostmode, for the log, and then each back. It listens again only when the rest is done.
        assertEquals(List.of("", "LISTEN", "MYCALL", "CMSG", "MYCALL N0CALL", "MYCALL", "CMSG 1", "CMSG", "LISTEN 1", "LISTEN"),
                modem.typed);
        assertFalse(driver.isOpen());
        driver.close(true);
    }

    private String saved() throws IOException {
        return Files.readString(folder.resolve(RESTORE_FILE)).split("\\[CHANGED BY PACTORRATT]\r\n")[1].replace("\r\n", "\n");
    }

    @Test
    void whatItChangesGoesBack() throws Exception {
        modem.licensed();
        for (String setting : List.of("LOCK", "BOX", "REMOTE", "HCR", "PDUPLEX")) {
            modem.set(setting, "1");
        }
        modem.set("LISTEN", "5");
        options.set(Ptc2exModem.PSK_LEVEL, 140);
        options.set(Ptc2exModem.FSK_LEVEL, 60);
        options.set(Ptc2exModem.HIGHEST_LEVEL, "Pactor-I");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        // The lock before the others, or they wouldn't do anything. It doesn't keep Listen out.
        assertEquals(List.of("LISTEN 0", "LOCK 0", "MYCALL N0AAA", "MYLEVEL 1", "PSKAMPL 140", "FSKAMPL 60", "BOX 0",
                "REMOTE 0", "CMSG 0", "HCR 0", "PDUPLEX 0"), changesTyped());
        assertEquals("140", modem.get("PSKAMPL"));
        assertEquals("0", modem.get("REMOTE"));
        // The settings window goes on showing the modem's own.
        assertEquals(15, type.modemsOwn(Ptc2exModem.PSK_LEVEL));

        driver.setListen(true);
        assertEquals("1", modem.get("LISTEN"));
        assertTrue(saved().contains("LISTEN = 1"), saved());
        sent();
        modem.typed.clear();
        driver.close(true);
        // Or what it hears would get into its answers at the prompt.
        assertEquals(List.of("%L 0", "JHOST0"), sent());
        assertEquals(List.of("LISTEN 5", "LOCK 1"), changesTyped().subList(9, 11));
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** What was typed at the prompt to change something. */
    private List<String> changesTyped() {
        return modem.typed.stream().filter(line -> line.matches("[A-Z]+ [^#]+")).toList();
    }

    /** The program ended without closing: the modem is in Hostmode, and has our values as its own. */
    @Test
    void afterACrashTheNextConnectKnowsTheModemsOwnValues() throws Exception {
        options.set(Ptc2exModem.PSK_LEVEL, 140);
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        modem.close();
        await("the loss", () -> heard.only("lost").size() == 1);
        driver.close(false);
        assertEquals("140", modem.get("PSKAMPL"));
        assertTrue(modem.isInHostmode());

        // The user has cleared their own level meanwhile, so the modem gets its own back.
        options.set(Ptc2exModem.PSK_LEVEL, null);
        modem.commands.clear();
        modem.typed.clear();
        assertTrue(open().connected());
        assertEquals(List.of("V", "JHOST0", "PT", "I"), sent());
        // First all of its own, then what is needed now.
        assertEquals(List.of("MYCALL N0CALL", "PSKAMPL 15", "CMSG 1", "MYCALL N0AAA", "CMSG 0"),
                changesTyped());
        assertTrue(notes.contains("Not put back last time: MYCALL, PSKAMPL, CMSG. Done now."), notes.toString());
        assertEquals(15, type.modemsOwn(Ptc2exModem.PSK_LEVEL));
        assertEquals("""
                LISTEN = 0
                MYCALL = N0AAA
                CMSG = 0
                """, saved());
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /**
     * The modem's own values aren't forgotten, however far the connect after a crash gets. It ends right after each of
     * these notes.
     */
    @Test
    void aCrashAndThenACancelledConnectLoseNothing() throws Exception {
        Map<String, String> own = modem.settings();
        options.set(Ptc2exModem.PSK_LEVEL, 140);
        init("TXDELAY = 9");
        assertTrue(open().connected());
        Map<String, String> crashed = modem.settings();
        String left = Files.readString(folder.resolve(RESTORE_FILE));
        driver.close(false);
        assertEquals(own, modem.settings());

        // Neither is wanted any more, so only what the crash left behind tells what they were.
        options.set(Ptc2exModem.PSK_LEVEL, null);
        init();
        for (String last : List.of("MYLEVEL:", "Not put back last time", "Set MYCALL to N0CALL", "Set PSKAMPL to 15",
                "Set CMSG to 1", "Set CMSG to 0", "Pactor is on channel", "Sent PT")) {
            crashed.forEach(modem::set);
            Files.writeString(folder.resolve(RESTORE_FILE), left);
            notes.clear();
            cancelAfter = last;
            assertThrows(InterruptedException.class, this::open, last);
            assertFalse(modem.isInHostmode());
            assertFalse(modem.isOpen());

            assertTrue(open().connected());
            assertEquals(15, type.modemsOwn(Ptc2exModem.PSK_LEVEL), last);
            assertEquals(own.get("TXDELAY"), modem.get("TXDELAY"), last);
            driver.close(false);
            assertEquals(own, modem.settings(), last);
            assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        }
    }

    /** At the prompt, what is typed could go out, so that has to end first. */
    @Test
    void aModemThatIsSendingInHostmodeIsStoppedFirst() throws Exception {
        modem.inHostmode().startFec();
        assertTrue(open().connected());
        assertEquals(List.of("#DD", "V", "JHOST0", "PT", "I"), sent());
        assertFalse(modem.onTheAir());
    }

    @Test
    void aModemThatWasJustSwitchedOn() throws Exception {
        modem.fresh();
        assertTrue(open().connected());
        assertEquals(List.of("LISTEN 0", "MYCALL N0AAA", "CMSG 0"), changesTyped());
    }

    @Test
    void theSimplestTerminalMode() throws Exception {
        modem.simpleTerminal();
        Map<String, String> own = modem.settings();
        assertEquals(OpenResult.connected("PTC-IIex 4.0", "N0AAA"), open());
        assertEquals(List.of(), prompts.said);
        assertEquals(15, type.modemsOwn(Ptc2exModem.PSK_LEVEL));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(modem.isInHostmode());
    }

    /** As a new modem has it: a line feed after each line at the prompt. */
    @Test
    void aModemWithLineFeeds() throws Exception {
        modem.set("LFIGNORE", "1");
        init("TXDELAY = 4");
        for (int i = 0; i < 2; i++) {
            Map<String, String> own = modem.settings();
            assertTrue(open().connected());
            assertEquals("Hello from the test##call later", parameters().backups().getFirst().values().get("CTEXT"));
            assertEquals("4", modem.get("TXDELAY"));
            driver.close(false);
            assertEquals(own, modem.settings());
            assertEquals(List.of(), prompts.said);
            modem.simpleTerminal();
        }
    }

    /** Each has a driver of its own. */
    @Test
    void theOtherModelIsNamed() throws Exception {
        for (Map.Entry<String, String> other : Map.of("A", "PTC-II", "C", "PTC-IIe", "B", "PTC-IIpro").entrySet()) {
            modem.model(other.getKey());
            OpenResult result = open();
            assertEquals(OpenResult.Outcome.FAILED, result.outcome());
            assertEquals("This is a " + other.getValue() + ". Pick SCS " + other.getValue()
                    + " under Settings → Modem, then connect.", result.message());
            assertEquals(List.of(), prompts.said);
            assertFalse(modem.isInHostmode());
            assertFalse(Files.exists(folder.resolve(FILES + "settings-backup.1")));
        }
    }

    // ---- what is only assumed about this modem

    /**
     * Another program can have left it in Packet. The manual has {@code PT} for that (10.4.15), but not what the modem
     * answers, so connecting mustn't depend on it.
     */
    @Test
    void itIsToldToDoPactorWhateverItAnswers() throws Exception {
        Map<String, String> own = modem.settings();
        for (Answer answer : List.of(new Answer(0, ""), new Answer(1, "PACTOR"), new Answer(2, "INVALID COMMAND"))) {
            notes.clear();
            OtherAnswers link = new OtherAnswers(modem, Map.of("PT", answer));
            assertEquals(OpenResult.connected("PTC-IIex 4.0", "N0AAA"), open(link));
            assertEquals(List.of("PT"), link.asked);
            assertTrue(notes.contains("Sent PT, so that it does Pactor and not Packet. Answered with code " + answer.code()
                    + (answer.text().isEmpty() ? "" : ": " + answer.text())), notes.toString());
            driver.close(false);
            assertEquals(own, modem.settings());
        }
        assertEquals(List.of(), prompts.said);
    }

    /** Without an answer at all, too. What follows is carried out, and not taken for a repeat. */
    @Test
    void aModemThatSaysNothingToThat() throws Exception {
        OtherAnswers link = new OtherAnswers(modem, Map.of("PT", new Answer(NOTHING, "")));
        assertEquals(OpenResult.connected("PTC-IIex 4.0", "N0AAA"), open(link));
        assertTrue(notes.contains("Sent PT, so that it does Pactor and not Packet. The modem stopped answering."),
                notes.toString());
        assertEquals(List.of("I"), sent());
    }

    /** Before it leaves Hostmode too, or it could come back to Packet's prompt. Only when it says that it is a PTC-IIex. */
    @Test
    void aModemThatAnotherProgramLeftInHostmode() throws Exception {
        for (String model : List.of("PTC-IIex", "PTC-II")) {
            modem.inHostmode();
            OtherAnswers link = new OtherAnswers(modem, Map.of("PT", new Answer(0, ""),
                    "V", new Answer(1, "SCS " + model + " Firmware Version V.4.0")));
            assertTrue(open(link).connected());
            assertEquals(model.equals("PTC-IIex") ? List.of("V", "PT", "PT") : List.of("V", "PT"), link.asked);
            driver.close(false);
        }
    }

    /** That only the Pactor channel answers this isn't in the manual. {@code PTCHN} says where Pactor is too. */
    @Test
    void aModemWhereNoChannelTellsThatItIsPactors() throws Exception {
        for (boolean left : List.of(false, true)) {
            if (left) {
                modem.inHostmode();
            }
            assertTrue(open(new OtherAnswers(modem, Map.of("%T", new Answer(0, "")))).connected());
            assertTrue(notes.contains("No channel answers %T, as only Pactor's should. Using channel "
                    + modem.get("PTCHN")), notes.toString());
            driver.call("N0XXX", false);
            await("the call", modem::onTheAir);
            driver.close(false);
            assertFalse(modem.onTheAir());
        }
    }

    /** It would be another station's callsign on the air. Hostmode could have one of its own for the channel. */
    @Test
    void aCallsignTheModemDoesNotTakeIsSaid() throws Exception {
        assertEquals(OpenResult.connected("PTC-IIex 4.0", "SCSPTC"),
                open(new OtherAnswers(modem, Map.of("I", new Answer(1, "SCSPTC")))));
        assertEquals(List.of("warn Callsign not set"), prompts.said);
        assertEquals("The PTC-IIex didn't take your callsign, N0AAA.\nOn the air it would use SCSPTC.",
                prompts.warnings.getFirst());
        driver.close(false);

        modem.refused.add("MYCALL");
        assertEquals(OpenResult.connected("PTC-IIex 4.0", "N0CALL"), open());
        assertTrue(prompts.warnings.get(1).endsWith("\nMYCALL = N0AAA: the PTC-IIex didn't take it, and has N0CALL."),
                prompts.warnings.get(1));
        assertTrue(prompts.warnings.get(2).endsWith("On the air it would use N0CALL."), prompts.warnings.get(2));
    }

    /** If its answers aren't like a PTC-II's, a setting couldn't be put back, so it is left alone. */
    @Test
    void aSettingThatIsShownInAnotherWayIsNotChanged() throws Exception {
        modem.shows("CMSG", "\rCONNECT TEXT IS ON\r").shows("TXDELAY", "\rTX-DELAY IS SHORT\r");
        init("TXDELAY = 4");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        assertEquals(List.of("LISTEN 0", "MYCALL N0AAA"), changesTyped());
        String said = prompts.warnings.getFirst();
        assertTrue(said.contains("\nCMSG = 0: the PTC-IIex doesn't show what it has, so it isn't changed."), said);
        assertTrue(said.contains("\nTXDELAY = 4: the PTC-IIex doesn't show what it has, so it isn't changed."), said);
        assertTrue(notes.contains("CMSG not understood, so asked again"));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** With {@code TONES} at 0, as in a new modem, it never links at Pactor-III (manual, 6.96). The user can choose that. */
    @Test
    void theLogSaysWhyNoLinkGetsToPactorThree() throws Exception {
        modem.licensed();
        for (String tones : List.of("0", "2", "3", "4")) {
            notes.clear();
            init("TONES = " + tones);
            assertTrue(open().connected());
            driver.close(false);
            assertEquals(Integer.parseInt(tones) < 3, notes.stream().anyMatch(note -> note.startsWith("TONES is")), tones);
        }
        notes.clear();
        init("TONES = 0");
        options.set(Ptc2exModem.HIGHEST_LEVEL, "Pactor-II");
        assertTrue(open().connected());
        assertTrue(notes.stream().noneMatch(note -> note.startsWith("TONES is")), notes.toString());
    }

    /** From a build that had no other SCS driver. A PTC-II's values are nothing for this modem. */
    @Test
    void whatAPtc2LeftBehindIsNotUsed() throws Exception {
        Path other = folder.resolve("ptc2-restore.txt");
        Files.writeString(other, "PSKAMPL = 900 / " + modem.get("PSKAMPL") + "\n");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        assertEquals(Integer.valueOf(own.get("PSKAMPL")), type.modemsOwn(Ptc2exModem.PSK_LEVEL));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertTrue(Files.exists(other));
    }

    // ---- the modem's own settings, the init file and backups

    private void init(String... lines) throws IOException {
        Files.createDirectories(folder.resolve(FILES));
        Files.writeString(folder.resolve(FILES + "init.ini"), "[INIT]\n" + String.join("\n", lines) + "\n");
    }

    private ModemParameters parameters() {
        return type.parameters(folder, options);
    }

    private ModemParameter parameter(String key) {
        return parameters().all().stream().filter(parameter -> parameter.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void theInitFileIsSetBeforeHostmodeAndGoesBack() throws Exception {
        init("TXDELAY = 04", "CWID = 4 2", "CYCLE = 2", "MAXERR = 100", "PHASE = +3");
        Map<String, String> own = modem.settings();
        assertNotEquals("4", own.get("TXDELAY"));
        assertTrue(open().connected());
        assertEquals(List.of(), prompts.said);
        // Each is looked at afterwards. What is right already isn't touched, and nothing about it goes through Hostmode.
        assertEquals(List.of("TXDELAY 4", "TXDELAY", "CWID 4 2", "CWID", "MAXERR 100", "MAXERR", "PHASE 3", "PHASE", "JHOST4"),
                modem.typed.subList(1 + 3 + 64 + 4, modem.typed.size()));
        assertEquals(List.of("PT", "I"), sent());
        assertEquals("4", modem.get("TXDELAY"));
        assertEquals("4  2", modem.get("CWID"));
        assertEquals(125, type.noAnswerSeconds());
        // The window shows what the modem itself has.
        assertEquals(own.get("TXDELAY"), parameters().modems(parameter("TXDELAY")));
        assertEquals("4", parameters().chosen(parameter("TXDELAY")));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** A locked modem takes no changes. */
    @Test
    void theInitFileOnALockedModem() throws Exception {
        modem.set("LOCK", "1");
        init("TXDELAY = 4");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        assertEquals("4", modem.get("TXDELAY"));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** It doesn't even show its settings, so it is open while they are read. */
    @Test
    void aLockedModemIsReadAndLockedAgain() throws Exception {
        modem.set("LOCK", "1");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        assertEquals("N0AAA", modem.get("MYCALL"));
        assertEquals("0", modem.get("LOCK"));
        String backup = Files.readString(folder.resolve(FILES + "settings-backup.1"));
        assertTrue(backup.contains("LOCK = 1") && backup.contains("TXDELAY = " + own.get("TXDELAY")), backup);
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));

        // A crash, then someone locks it, and the next connect is cut short while it reads the settings.
        assertTrue(open().connected());
        modem.close();
        await("the loss", () -> heard.only("lost").size() == 1);
        driver.close(false);
        heard.events.clear();
        modem.set("LOCK", "1");
        AtomicBoolean cancelled = new AtomicBoolean();
        modem.addByteListener((transmit, data, offset, length) -> {
            if (transmit && new String(data, StandardCharsets.ISO_8859_1).equals("SPACE\r")
                    && cancelled.compareAndSet(false, true)) {
                Thread.currentThread().interrupt();
            }
        });
        assertThrows(InterruptedException.class, this::open);
        assertFalse(modem.isOpen());
        assertEquals("1", modem.get("LOCK"));
        assertEquals("N0AAA", modem.get("MYCALL"));

        // What the crash left behind is still known.
        assertTrue(open().connected());
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    @Test
    void whatTheModemDoesNotTakeIsNamed() throws Exception {
        modem.refused.add("TXDELAY");
        init("TXDELAY = 4", "CSDELAY = 9", "MARK = 5000", "LOCK = 1");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        assertEquals("9", modem.get("CSDELAY"));
        assertEquals(1, prompts.warnings.size());
        String said = prompts.warnings.getFirst();
        assertTrue(said.contains("TXDELAY = 4: the PTC-IIex didn't take it, and has " + own.get("TXDELAY")), said);
        assertTrue(said.contains("MARK = 5000: must be 300 to 2700."), said);
        assertTrue(said.contains("LOCK = 1: "), said);
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    @Test
    void afterACrashAnInitValueGoesBackToo() throws Exception {
        init("TXDELAY = 4", "CSDELAY = 9");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        modem.close();
        await("the loss", () -> heard.only("lost").size() == 1);
        driver.close(false);
        assertEquals("4", modem.get("TXDELAY"));

        init("CSDELAY = 9");
        assertTrue(open().connected());
        assertEquals(own.get("TXDELAY"), modem.get("TXDELAY"));
        assertEquals("9", modem.get("CSDELAY"));
        // Its own, not what the crash had left on it.
        for (SettingsBackup backup : parameters().backups()) {
            assertEquals(own.get("TXDELAY"), backup.values().get("TXDELAY"));
            assertEquals(own.get("CSDELAY"), backup.values().get("CSDELAY"));
            assertEquals("N0CALL", backup.values().get("MYCALL"));
        }
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** The commands themselves don't say what they change. */
    @Test
    void whatAMacroChangedGoesBackToo() throws Exception {
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        driver.macroCommand("#MAXUP 9");
        driver.sendTyped(List.of("#MAXDOWN 9"));
        assertEquals("9", modem.get("MAXUP"));
        assertEquals("9", modem.get("MAXDOWN"));
        notes.clear();
        driver.close(false);
        // The only proof in a volunteer's log that Hostmode changes a setting.
        assertTrue(notes.stream().anyMatch(note -> note.matches("MAXDOWN: .*: 9")), notes.toString());
        assertEquals(own, modem.settings());
    }

    @Test
    void aBackupAtEveryConnect() throws Exception {
        for (int i = 1; i <= 6; i++) {
            modem.set("TXDELAY", String.valueOf(i));
            assertTrue(open().connected());
            driver.close(false);
        }
        List<SettingsBackup> backups = parameters().backups();
        assertEquals(List.of("6", "5", "4", "3", "2"), backups.stream().map(b -> b.values().get("TXDELAY")).toList());
        Map<String, String> newest = backups.getFirst().values();
        // All but the version, which isn't a setting.
        assertEquals(62, newest.size());
        assertEquals("Hello from the test##call later", newest.get("CTEXT"));
        assertTrue(newest.get("NAVTEX").contains("DISABLED"));
        assertEquals("PTC-IIex 4.0, N0CALL", backups.getFirst().modem());
    }

    /** In Hostmode it would only say OK, and nobody has seen a PTC-IIex take them there. At its prompt it shows them. */
    @Test
    void aChangeWhileConnectedCountsFromTheNextConnect() throws Exception {
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        sent();
        for (Map.Entry<String, String> change : Map.of("TXDELAY", "9", "PSKAMPL", "150", "MAXERR", "200").entrySet()) {
            parameters().choose(parameter(change.getKey()), change.getValue());
            assertFalse(driver.setParameter(change.getKey(), change.getValue()));
            assertEquals(own.get(change.getKey()), modem.get(change.getKey()));
        }
        assertEquals(List.of(), sent());
        driver.close(false);

        assertTrue(open().connected());
        assertEquals("9", modem.get("TXDELAY"));
        assertEquals("150", modem.get("PSKAMPL"));
        assertEquals(250, type.noAnswerSeconds());
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    // ---- restoring a backup

    private SettingsVisit visit() throws Exception {
        return type.visitSettings(new DriverContext(new DebugLog(folder), folder, () -> modem, null, note -> {
        }), options, prompts);
    }

    @Test
    void afterAResetTheBackupGoesBack() throws Exception {
        modem.set("LOCK", "1");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        driver.close(false);

        Map.of("MYCALL", "SCSPTC", "TXDELAY", "4", "CWID", "1  0", "CTEXT", "PTC-IIex System", "LOCK", "0", "PHASE", "5",
                "SERBAUD", "9600 BD").forEach(modem::set);
        modem.typed.clear();
        modem.commands.clear();
        try (SettingsVisit visit = visit()) {
            assertEquals("PTC-IIex 4.0, SCSPTC", visit.modem());
            SettingsBackup before = parameters().backups().getFirst();
            List<Difference> found = visit.differences(before);
            assertEquals(Set.of("MYCALL", "TXDELAY", "CWID", "CTEXT", "LOCK", "PHASE", "SERBAUD"),
                    found.stream().map(Difference::key).collect(Collectors.toSet()));
            assertEquals(List.of(), visit.restore(found));
            assertEquals(own.get("CTEXT"), modem.get("CTEXT"));
            assertEquals(List.of(), visit.differences(before));
            // What it had before that isn't lost.
            assertEquals("SCSPTC", parameters().backups().getFirst().values().get("MYCALL"));
        }
        own.put("SERBAUD", "9600 BD (auto)");
        assertEquals(own, modem.settings());
        assertFalse(modem.isInHostmode());
        assertFalse(modem.isOpen());
        // All of it at the prompt.
        assertEquals(List.of(), modem.commands);
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        // The lock last, or it would keep the others out.
        assertEquals("LOCK 1", modem.typed.stream().filter(typed -> typed.contains(" ") && !typed.contains("#")).toList().getLast());
    }

    @Test
    void onlyWhatWasChosenIsRestored() throws Exception {
        assertTrue(open().connected());
        driver.close(false);
        String own = modem.get("TXDELAY");
        modem.set("TXDELAY", "20");
        modem.set("CSDELAY", "20");
        modem.set("MAXUP", "20");
        modem.refused.add("MAXUP");
        try (SettingsVisit visit = visit()) {
            List<Difference> found = visit.differences(parameters().backups().getFirst());
            assertEquals(3, found.size());
            List<Difference> failed = visit.restore(found.stream().filter(d -> !d.key().equals("CSDELAY")).toList());
            assertEquals(List.of("MAXUP"), failed.stream().map(Difference::key).toList());
            assertEquals(List.of("CSDELAY", "MAXUP"), visit.differences(parameters().backups().get(1)).stream()
                    .map(Difference::key).sorted().toList());
        }
        assertEquals(own, modem.get("TXDELAY"));
        assertEquals("20", modem.get("CSDELAY"));
    }

    @Test
    void aBackupIsOnlyForTheSameKindOfModem() throws Exception {
        modem.model("A");
        assertTrue(assertThrows(IOException.class, this::visit).getMessage().startsWith("This is a PTC-II."));
        assertFalse(modem.isOpen());
    }

    /** A real PTC-IIe did, right behind an answer, and that connect failed. */
    @Test
    void aModemThatReportsItsStatusInBetween() throws Exception {
        modem.reportsStatus();
        Map<String, String> own = modem.settings();
        assertEquals(OpenResult.connected("PTC-IIex 4.0", "N0AAA"), open());
        assertEquals(15, type.modemsOwn(Ptc2exModem.PSK_LEVEL));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        modem.simpleTerminal();
        assertTrue(open().connected());
    }

    /** The question comes before anything is changed. */
    @Test
    void anotherModelIsAskedAbout() throws Exception {
        modem.model("F");
        assertEquals(OpenResult.Outcome.CANCELLED, open().outcome());
        assertEquals(1, prompts.said.size());
        assertFalse(modem.isInHostmode());
        assertEquals(List.of(), modem.commands);
        driver = driver(modem, folder);
        assertEquals(OpenResult.connected("PTC-IInet 4.0", "N0AAA"),
                driver.open(OwnCalls.onlyPactor("N0AAA"), options, new RecordingPrompts(true), heard));
        // Only a PTC-IIex is known to have it. Another could take it for the P of Packet.
        assertFalse(sent().contains("PT"));
    }

    @Test
    void withoutALicenseThereIsNoPactorThree() throws Exception {
        modem.set("MYLEVEL", "3");
        assertTrue(open().connected());
        assertEquals("2", modem.get("MYLEVEL"));
        assertTrue(driver.fec().custom().stream().noneMatch(fec -> fec.level() == 3));
        assertThrows(IOException.class, () -> driver.sendFec("no", new Fec(3, 1, Cycle.SHORT, 1)));
        driver.close(false);
        assertEquals("3", modem.get("MYLEVEL"));

        modem.licensed();
        assertTrue(open().connected());
        assertEquals("3", modem.get("MYLEVEL"));
        assertEquals(List.of("Normal"), driver.fec().modes().stream().map(FecMode::name).toList());
        assertTrue(driver.fec().custom().contains(new Fec(3, 6, Cycle.LONG, 5)));
    }

    // ---- connecting when it can't

    @Test
    void noModem() throws Exception {
        modem.switchOff();
        OpenResult result = open();
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().startsWith("No answer from a PTC-IIex"), result.message());
        assertTrue(result.message().contains("connect once more"), result.message());
        assertFalse(driver.isOpen());
    }

    @Test
    void aModemInAnotherMenuIsLeftAlone() throws Exception {
        modem.elsewhere();
        OpenResult result = open();
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().contains("not with the PTC-IIex's prompt"), result.message());
        assertEquals(List.of("", "", ""), modem.typed);
    }

    /** Nothing may be typed where it could go to another station, not even a return. */
    @Test
    void aModemThatIsOnTheAirAtItsPromptIsLeftAlone() throws Exception {
        modem.startFec();
        OpenResult result = open();
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().contains("PactorRATT didn't start"), result.message());
        assertEquals(List.of(), modem.typed);
    }

    /** A real PTC-II shows a call as standby, so its first driver left Hostmode in the middle of one. */
    @Test
    void aCallIsEndedBeforeLeavingHostmode() throws Exception {
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        driver.call("N0XXX", false);
        await("the call", modem::onTheAir);
        assertEquals("calling", driver.linkState().modeName());
        assertEquals("The PTC-IIex is still busy.",
                assertThrows(IOException.class, () -> driver.call("N0YYY", false)).getMessage());
        assertThrows(IOException.class, () -> driver.sendFec("CQ", NORMAL));
        sent();
        driver.close(false);
        assertEquals(List.of("#DD", "JHOST0"), sent());
        assertFalse(modem.onTheAir());
        assertEquals(own, modem.settings());
    }

    @Test
    void aCallsignTheModemWouldCutOff() throws Exception {
        driver = driver(modem, folder);
        assertEquals(OpenResult.Outcome.FAILED, driver.open(OwnCalls.onlyPactor("N0AAA/MOBILE"), options, prompts, heard).outcome());
        assertEquals(List.of(), modem.typed);
        assertTrue(open().connected());
        assertThrows(IOException.class, () -> driver.call("N0AAA/MOBILE", false));
        assertThrows(IOException.class, () -> driver.call("N0AAA,3582.6", false));
    }

    @Test
    void audioLevelsOutOfRangeAreCaughtBeforeConnecting() {
        options.set(Ptc2exModem.PORT.port, "COM13");
        assertNull(type.notReady(options));
        options.set(Ptc2exModem.PSK_LEVEL, 3001);
        assertTrue(type.notReady(options).startsWith("PSK audio level (mV) must be 30 to 3000"));
        options.set(Ptc2exModem.PSK_LEVEL, 3000);
        options.set(Ptc2exModem.FSK_LEVEL, 29);
        assertTrue(type.notReady(options).startsWith("FSK"));
    }

    /** A lock that was only typed goes too. */
    @Test
    void aModemThatTheUserLocksIsOpenAgainAfterwards() throws Exception {
        init("TXDELAY = 9");
        Map<String, String> own = modem.settings();
        assertEquals("0", own.get("LOCK"));
        assertTrue(open().connected());
        driver.sendTyped(List.of("#LOCK 1"));
        assertEquals("1", modem.get("LOCK"));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    @Test
    void cancellingAConnectPutsEverythingBack() throws Exception {
        Map<String, String> own = modem.settings();
        for (int afterMs : List.of(200, 700, 1_200)) {
            AtomicReference<Object> end = new AtomicReference<>();
            Thread connecting = new Thread(() -> {
                try {
                    end.set(open());
                } catch (Throwable t) {
                    end.set(t);
                }
            });
            connecting.start();
            Thread.sleep(afterMs);
            connecting.interrupt();
            connecting.join(20_000);
            assertFalse(connecting.isAlive());
            if (end.get() instanceof OpenResult) {
                driver.close(false);
            } else {
                assertTrue(end.get() instanceof InterruptedException, "" + end.get());
            }
            assertFalse(modem.isInHostmode());
            assertFalse(modem.isOpen());
            assertEquals(own, modem.settings());
            assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        }
    }

    @Test
    void aModemThatStopsAnswering() throws Exception {
        assertTrue(open().connected());
        modem.switchOff();
        await("the loss", () -> heard.only("lost").size() == 1);
        assertFalse(driver.isOpen());
        assertThrows(IOException.class, () -> driver.sendText("no"));
        assertTrue(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    // ---- a bad cable

    /** Every fault the protocol can put right, each during a command that must be carried out once. */
    @Test
    void aBadCableLosesAndRepeatsNothing() throws Exception {
        assertTrue(open().connected());
        sent();
        for (Fault fault : Fault.values()) {
            for (int i = 0; i < 4; i++) {
                modem.faults(fault);
                driver.macroCommand("#CWID " + i);
            }
        }
        assertEquals(16, sent().size());
        modem.faults(Fault.ANSWER_DAMAGED, Fault.LOST, Fault.ASKED_AGAIN, Fault.ANSWER_LOST);
        driver.macroCommand("#CWID 9");
        assertEquals(List.of("#CWID 9"), sent());
        assertEquals(List.of(), heard.only("lost"));
    }

    // ---- FEC

    @Test
    void sendsFecAndSaysWhenItIsOver() throws Exception {
        assertTrue(open().connected());
        sent();
        assertEquals("U 1*2 + 6 char(s) + D", driver.sendFec("CQ CQ", NORMAL));
        assertEquals(List.of("#U *2", "#U 1", "text 6", "#D"), sent());
        assertEquals(Mode.FEC, driver.linkState().mode());
        await("the end", () -> heard.only("fec").size() == 1);
        assertEquals(Mode.STANDBY, driver.linkState().mode());

        String longText = "0123456789".repeat(60);
        driver.sendFec(longText, new Fec(2, 400, Cycle.LONG, 1));
        assertEquals(List.of("#U *1", "#U 9", "text 256", "text 256", "text 89", "#D"), sent());
        await("the end", () -> heard.only("fec").size() == 2);
        // The modem names the station it was last linked with after each, which is no link that ended.
        Thread.sleep(400);
        assertEquals(List.of(), heard.only("down", "up", "call"));
        assertEquals("P-II 400", heard.states.stream().filter(s -> s.mode() == Mode.FEC && s.speed() != null)
                .toList().getLast().speed().label());
    }

    @Test
    void anAbortStopsFec() throws Exception {
        assertTrue(open().connected());
        driver.sendFec("0123456789".repeat(100), Fec.pactor1(100, 5));
        sent();
        List<String> told = new ArrayList<>();
        assertTrue(driver.abort(AbortWhat.FEC, progress(told)));
        assertEquals(List.of("attempted"), told);
        assertEquals(List.of("#DD"), sent());
        assertFalse(modem.onTheAir());
        await("the end", () -> heard.only("fec").size() == 1);
        // And it can send again.
        driver.sendFec("CQ", NORMAL);
        await("the end", () -> heard.only("fec").size() == 2);
    }

    private static ModemDriver.AbortProgress progress(List<String> told) {
        return new ModemDriver.AbortProgress() {
            @Override
            public void attempted() {
                told.add("attempted");
            }

            @Override
            public void retrying() {
                told.add("retrying");
            }
        };
    }

    // ---- links, as far as they are known

    /** Two stations. {@code other} is any driver. */
    private void link(ModemDriver other, RecordingListener theirs) throws Exception {
        driver.call("N0BBB", false);
        await("the link", () -> heard.only("up").size() == 1 && theirs.only("up").size() == 1);
        assertEquals(List.of("up N0BBB"), heard.only("up"));
        assertEquals(List.of("up N0AAA"), theirs.only("up"));
        await("the roles", () -> role(heard) == Role.ISS && role(theirs) == Role.IRS);

        driver.sendText("hello\nthere");
        await("the text", () -> text(theirs).equals("hello\rthere\r"));
        driver.sendThenChangeover("over to you");
        await("the changeover", () -> role(heard) == Role.IRS && role(theirs) == Role.ISS);
        assertEquals("hello\rthere\rover to you\r", text(theirs));
        other.sendText("thanks");
        await("the answer", () -> text(heard).equals("thanks\r"));
        driver.seize();
        await("the seize", () -> role(heard) == Role.ISS && role(theirs) == Role.IRS);
        driver.changeoverNow();
        await("the changeover", () -> role(heard) == Role.IRS && role(theirs) == Role.ISS);
    }

    private static Role role(RecordingListener from) {
        return from.states.stream().map(LinkState::role).filter(java.util.Objects::nonNull)
                .reduce((first, second) -> second).orElse(null);
    }

    private static String text(RecordingListener from) {
        return from.only("text").stream().map(e -> e.substring(5)).collect(Collectors.joining())
                .replace("\\r", "\r");
    }

    @Test
    void aLinkWithAnotherPtc() throws Exception {
        SimPtc2 theirModem = new SimPtc2(air[1]).model("D");
        RecordingListener theirs = new RecordingListener();
        ModemDriver other = driver(theirModem, Files.createDirectory(folder.resolve("other")));
        assertTrue(other.open(OwnCalls.onlyPactor("N0BBB"), options, prompts, theirs).connected());
        assertTrue(open().connected());
        link(other, theirs);
        assertEquals("P-II 100", heard.states.stream().filter(s -> s.speed() != null).toList().getLast().speed().label());

        // As IRS, it has to take the link before it can end it.
        sent();
        assertEquals("%I, %C, then de N0AAA SK + D", driver.disconnectNow("de N0AAA SK"));
        assertEquals(List.of("%I", "%C", "text 12", "D"), sent());
        await("the end", () -> heard.only("down").size() == 1 && theirs.only("down").size() == 1);
        assertEquals(List.of("down DISCONNECTED fm N0BBB"), heard.only("down"));
        assertTrue(text(theirs).endsWith("de N0AAA SK\r"));

        // Again, with an abort.
        driver.call("N0BBB", true);
        await("the link", () -> heard.only("up").size() == 2);
        assertEquals("up N0BBB via LONGPATH", heard.only("up").getLast());
        assertTrue(driver.abort(AbortWhat.LINK, progress(new ArrayList<>())));
        await("the end", () -> heard.only("down").size() == 2);
        Thread.sleep(300);
        assertEquals(2, heard.only("down").size());
        assertEquals(List.of(), theirModem.wrong);
    }

    /** The simulated modem would send its own text and take the link, as the manual says (6.25). */
    @Test
    void beingCalledDoesNotSendTheModemsOwnText() throws Exception {
        SimPtc2 theirModem = new SimPtc2(air[1]).model("D");
        RecordingListener theirs = new RecordingListener();
        ModemDriver other = driver(theirModem, Files.createDirectory(folder.resolve("other")));
        assertTrue(other.open(OwnCalls.onlyPactor("N0BBB"), options, prompts, theirs).connected());
        assertTrue(open().connected());
        other.call("N0AAA", false);
        await("the link", () -> heard.only("up").size() == 1 && theirs.only("up").size() == 1);
        Thread.sleep(1_000);
        assertEquals(Role.IRS, role(heard));
        assertEquals("", text(theirs));
        assertTrue(other.abort(AbortWhat.LINK, progress(new ArrayList<>())));
        await("the end", () -> !modem.onTheAir());

        // With it on, that is what would happen, so the test above means something.
        modem.set("CMSG", "1");
        other.call("N0AAA", false);
        await("the modem's own text", () -> text(theirs).equals(SimPtc2.CONNECT_TEXT));
        assertEquals(Role.ISS, role(heard));
    }

    @Test
    void aLinkWithAPk232() throws Exception {
        SimTnc theirTnc = new SimTnc(air[1], false);
        Path theirFolder = Files.createDirectory(folder.resolve("other"));
        Rig.knownFirmware(theirFolder);
        RecordingListener theirs = new RecordingListener();
        ModemDriver other = new Pk232Modem().driver(new DriverContext(new DebugLog(theirFolder), theirFolder,
                () -> theirTnc, null, note -> {
        }));
        drivers.add(other);
        assertTrue(other.open(OwnCalls.onlyPactor("N0BBB"), new OptionValues(), prompts, theirs).connected());
        assertTrue(open().connected());
        link(other, theirs);
        assertEquals("P-I 100", heard.states.stream().filter(s -> s.speed() != null).toList().getLast().speed().label());
        other.sendThenDisconnect("bye");
        await("the end", () -> heard.only("down").size() == 1 && theirs.only("down").size() == 1);
        assertTrue(text(heard).endsWith("bye\r"));
    }

    @Test
    void aCallNobodyAnswers() throws Exception {
        assertTrue(open().connected());
        driver.call("N0XXX", false);
        await("the end", () -> heard.only("call").size() == 1);
        // The modem says so a moment before it stops.
        assertFalse(modem.onTheAir());
        driver.call("N0XXX", false);
        await("the call", () -> modem.onTheAir());
        sent();
        assertEquals("DD", driver.cancelCall());
        assertEquals(List.of("#DD"), sent());
        Thread.sleep(500);
        assertFalse(modem.onTheAir());
        assertEquals(1, heard.only("call").size());
        assertEquals(List.of(), heard.only("up", "down"));
    }

    @Test
    void listensForOthers() throws Exception {
        assertTrue(open().connected());
        air[1].send("FEC\tN0BBB\t*\t4351");
        Thread.sleep(300);
        assertEquals(List.of(), heard.only("text"));
        driver.setListen(true);
        assertEquals(Mode.LISTEN, driver.linkState().mode());
        air[1].send("FEC\tN0BBB\t*\t4351");
        await("the text", () -> text(heard).endsWith("CQ"));
        // It listens again by itself after FEC.
        driver.sendFec("CQ", NORMAL);
        await("the end", () -> heard.only("fec").size() == 1);
        assertEquals(Mode.LISTEN, driver.linkState().mode());
        driver.setListen(false);
        assertEquals(Mode.STANDBY, driver.linkState().mode());
    }

    // ---- commands the user writes

    @Test
    void commandsFromMacrosAndTheDebugMonitor() throws Exception {
        assertTrue(open().connected());
        sent();
        driver.macroCommand("#CWID 1 2");
        driver.sendTyped(List.of(" %V "));
        assertEquals(List.of("#CWID 1 2", "%V"), sent());
        for (String refused : List.of("JHOST0", "#RESTART", "PSKA 100", "PR", "#OFF")) {
            assertThrows(IOException.class, () -> driver.macroCommand(refused), refused);
            assertThrows(IOException.class, () -> driver.sendTyped(List.of(refused)), refused);
        }
        assertEquals("stay", assertThrows(IOException.class, () -> driver.macroCommand("jhost0")).getMessage()
                .replaceAll(".*(stay).*", "$1"));
        assertEquals(List.of(), sent());
        assertTrue(modem.isInHostmode());
    }

    // ---- a modem that answers something else

    private static final int NOTHING = -1;

    /** @param code 0 is OK, 1 has a text with it, 2 is a refusal, and {@link #NOTHING} is no answer */
    private record Answer(int code, String text) {
    }

    /**
     * Between the driver and the simulated modem. Some of Hostmode's commands never get there, and are answered here.
     * What the driver sends and gets is made and read here, without its code.
     */
    private static final class OtherAnswers extends TestLink {

        private final SimPtc2 modem;
        private final Map<String, Answer> answers;
        /** Those that were answered here, in order. */
        final List<String> asked = new ArrayList<>();
        private byte[] unread = {};

        private OtherAnswers(SimPtc2 modem, Map<String, Answer> answers) {
            this.modem = modem;
            this.answers = answers;
        }

        @Override
        public void write(byte[] data) throws IOException {
            boolean command = data.length > 7 && (data[0] & data[1] & 0xFF) == 0xAA && (data[3] & 1) == 1;
            String asks = command ? new String(data, 5, data[4] + 1, StandardCharsets.US_ASCII) : "";
            Answer answer = answers.get(asks);
            if (answer == null) {
                modem.write(data);
                return;
            }
            asked.add(asks);
            // It gets another packet in its place, or it would take the next one for a repeat.
            modem.write(packet(new byte[] {(byte) 255, data[3], 0, 'G'}));
            byte[] dropped = new byte[64];
            for (int n = 0, all = 0; n > 0 || all == 0; all += n) {
                n = modem.read(dropped);
            }
            if (answer.code() == NOTHING) {
                return;
            }
            byte[] text = answer.text().getBytes(StandardCharsets.US_ASCII);
            byte[] reply = new byte[text.length + (answer.code() == 0 ? 2 : 3)];
            reply[0] = data[2];
            reply[1] = (byte) answer.code();
            System.arraycopy(text, 0, reply, 2, text.length);
            unread = packet(reply);
        }

        private static byte[] packet(byte[] body) {
            int crc = 0xFFFF;
            for (byte b : body) {
                for (int bit = 0; bit < 8; bit++) {
                    crc = ((crc ^ b >> bit) & 1) == 1 ? crc >> 1 ^ 0x8408 : crc >> 1;
                }
            }
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            all.writeBytes(body);
            all.write(~crc);
            all.write(~crc >> 8);
            ByteArrayOutputStream packet = new ByteArrayOutputStream();
            packet.write(0xAA);
            packet.write(0xAA);
            for (byte b : all.toByteArray()) {
                packet.write(b);
                if (b == (byte) 0xAA) {
                    packet.write(0);
                }
            }
            return packet.toByteArray();
        }

        @Override
        public int read(byte[] buf) {
            if (unread.length == 0) {
                return modem.read(buf);
            }
            int n = unread.length;
            System.arraycopy(unread, 0, buf, 0, n);
            unread = new byte[0];
            return n;
        }

        @Override
        public void open(PortSettings settings) {
            modem.open(settings);
        }

        @Override
        public void close() {
            modem.close();
        }

        @Override
        public boolean isOpen() {
            return modem.isOpen();
        }

        @Override
        public String portName() {
            return modem.portName();
        }
    }
}

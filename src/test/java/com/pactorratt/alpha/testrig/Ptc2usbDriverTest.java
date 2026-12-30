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
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.SettingsBackup;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.SettingsVisit.Difference;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.ptc2usb.Ptc2usbModem;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.PortSettings;
import com.pactorratt.alpha.serial.SerialByteListener;
import com.pactorratt.alpha.testrig.SimPtc2.Fault;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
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

/** The PTC-IIusb driver with a simulated modem. What is only guessed about the modem is listed in {@link SimPtc2}. */
@Execution(ExecutionMode.CONCURRENT)
class Ptc2usbDriverTest {

    private static final String FILES = "modems/PTC-IIusb/";
    private static final String RESTORE_FILE = FILES + "settings-backup-restore";
    private static final Fec NORMAL = Fec.pactor1(100, 2);

    @TempDir
    Path folder;
    private final SimAir[] air = SimAir.pair();
    private final SimPtc2 modem = new SimPtc2(air[0]).model("E");

    {
        // What the driver would set, and what both real ones here have. ScsTonesTest is about the others.
        modem.set("TONES", "4");
    }
    private final Ptc2usbModem type = new Ptc2usbModem();
    private final OptionValues options = new OptionValues();
    private final RecordingListener heard = new RecordingListener();
    private final RecordingPrompts prompts = new RecordingPrompts(false);
    private final List<ModemDriver> drivers = new ArrayList<>();
    /** What the drivers put in the log, in words. */
    private final List<String> notes = new CopyOnWriteArrayList<>();
    private ModemDriver driver;

    @AfterEach
    void nothingWasDoneThatMustNotBe() {
        drivers.forEach(d -> d.close(false));
        assertEquals(List.of(), modem.wrong);
    }

    private ModemDriver driver(ByteLink to, Path folder) {
        DebugLog log = new DebugLog(folder);
        log.copyTo(notes::add);
        ModemDriver made = type.driver(new DriverContext(log, folder, () -> to, null, note -> {
        }));
        drivers.add(made);
        return made;
    }

    private OpenResult open() throws InterruptedException {
        driver = driver(modem, folder);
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

    /** As if the program had crashed: the modem is in Hostmode, with our values. */
    private void crash() throws Exception {
        assertTrue(open().connected());
        modem.close();
        await("the loss", () -> heard.only("lost").size() == 1);
        driver.close(false);
        assertEquals("N0AAA", modem.get("MYCALL"));
        assertTrue(modem.isInHostmode());
        modem.commands.clear();
    }

    /** What was sent since the last call, without the connect. */
    private List<String> sent() {
        List<String> sent = List.copyOf(modem.commands);
        modem.commands.clear();
        return sent;
    }

    // ---- connecting

    /** What is typed to read everything: first Listen is switched off, for which it is asked, set and looked at. */
    private static final int READING = 1 + 64 + 3;

    @Test
    void readsEverythingAtThePromptAndChangesThingsInHostmodeOnly() throws Exception {
        Map<String, String> own = modem.settings();
        assertEquals(OpenResult.connected("PTC-IIusb 4.0", "N0AAA"), open());
        assertTrue(modem.isInHostmode());
        assertEquals("", modem.typed.getFirst());
        assertEquals("JHOST4", modem.typed.getLast());
        assertEquals(READING + 1, modem.typed.size());
        // To Pactor, in case another program left it in Packet. This simulated modem refuses that, which must not
        // matter. Then only what isn't right already: Box and REMote are off, and there are no levels of the user's.
        assertEquals(List.of("PT", "I N0AAA", "#CMSG 0", "I"), sent());
        assertEquals("""
                LISTEN = 0
                MYCALL = N0AAA
                CMSG = 0
                """, saved());
        assertEquals(List.of(), prompts.said);
        assertEquals(15, type.modemsOwn(Ptc2usbModem.PSK_LEVEL));
        assertEquals(200, type.modemsOwn(Ptc2usbModem.FSK_LEVEL));
        assertEquals(44, type.noAnswerSeconds());

        driver.close(false);
        assertFalse(modem.isInHostmode());
        assertFalse(modem.isOpen());
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        // Back at the prompt: what they are now, then each gets its own value and is looked at again.
        assertEquals(List.of("JHOST0"), sent());
        assertEquals(List.of("", "LISTEN", "MYCALL", "CMSG", "MYCALL N0CALL", "MYCALL", "CMSG 1", "CMSG", "LISTEN 1",
                "LISTEN"), modem.typed.subList(READING + 1, modem.typed.size()));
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
        options.set(Ptc2usbModem.PSK_LEVEL, 140);
        options.set(Ptc2usbModem.FSK_LEVEL, 60);
        options.set(Ptc2usbModem.HIGHEST_LEVEL, "Pactor-I");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        // The lock is open already, or it would have shown none of them.
        assertEquals(List.of("PT", "I N0AAA", "#MYLEVEL 1", "#PSKAMPL 140", "#FSKAMPL 60", "#BOX 0",
                "#REMOTE 0", "#CMSG 0", "#HCR 0", "#PDUPLEX 0", "I"), sent());
        assertEquals("140", modem.get("PSKAMPL"));
        assertEquals("0", modem.get("REMOTE"));
        // The settings window goes on showing the modem's own.
        assertEquals(15, type.modemsOwn(Ptc2usbModem.PSK_LEVEL));

        driver.setListen(true);
        assertEquals("1", modem.get("LISTEN"));
        assertTrue(saved().contains("LISTEN = 1"), saved());
        driver.close(true);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** Hostmode says OK to everything, so the log of a real one has to show what it did. */
    @Test
    void theLogShowsWhetherHostmodeChangedAnything() throws Exception {
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        // As if the command for it had done nothing.
        modem.set("CMSG", "1");
        driver.close(false);
        assertEquals(List.of("After Hostmode, LISTEN is 0, as it was set", "After Hostmode, MYCALL is N0AAA, as it was set",
                "After Hostmode, CMSG is 1, but was set to 0"),
                notes.stream().filter(note -> note.startsWith("After")).toList());
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));

        // The volunteer's test: everything is read after a typed command, and what it changed goes back.
        assertTrue(open().connected());
        notes.clear();
        driver.sendTyped(List.of("#TXDELAY 9"));
        driver.close(false);
        assertEquals(1, notes.stream().filter(note -> note.startsWith("TXDELAY: TX-DELAY: 9")).count(), notes.toString());
        assertEquals(own, modem.settings());
        // The connect text can be personal.
        assertTrue(notes.stream().noneMatch(note -> note.contains("Hello from the test")), notes.toString());
    }

    /** The program ended without closing: the modem is in Hostmode, and has our values as its own. */
    @Test
    void afterACrashTheNextConnectKnowsTheModemsOwnValues() throws Exception {
        options.set(Ptc2usbModem.PSK_LEVEL, 140);
        Map<String, String> own = modem.settings();
        crash();
        assertEquals("140", modem.get("PSKAMPL"));

        // The user has cleared their own level meanwhile, so the modem gets its own back.
        options.set(Ptc2usbModem.PSK_LEVEL, null);
        assertTrue(open().connected());
        assertEquals(List.of("PT", "JHOST0", "PT", "I N0AAA", "#CMSG 0", "I"), sent());
        assertEquals(15, type.modemsOwn(Ptc2usbModem.PSK_LEVEL));
        assertEquals("""
                LISTEN = 0
                MYCALL = N0AAA
                CMSG = 0
                """, saved());
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** At the prompt, what is typed could go out, so that has to end first. */
    @Test
    void aModemThatIsSendingInHostmodeIsStoppedFirst() throws Exception {
        modem.inHostmode().startFec();
        assertTrue(open().connected());
        assertEquals(List.of("#DD", "PT", "JHOST0", "PT", "I N0AAA", "#CMSG 0", "I"), sent());
        assertFalse(modem.onTheAir());
    }

    /** The program is closed while it shows a message, and the modem still has what the crash before left on it. */
    @Test
    void cancellingTheConnectAfterACrashPutsEverythingBack() throws Exception {
        Map<String, String> own = modem.settings();
        crash();
        init("NONSENSE = 1");
        ModemPrompts closing = (ModemPrompts) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {ModemPrompts.class}, (self, method, args) -> {
                    throw new InterruptedException(method.getName());
                });
        driver = driver(modem, folder);
        assertEquals("warn", assertThrows(InterruptedException.class,
                () -> driver.open(OwnCalls.onlyPactor("N0AAA"), options, closing, heard)).getMessage());
        assertEquals(own, modem.settings());
        assertFalse(modem.isInHostmode());
        assertFalse(modem.isOpen());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    // ---- Pactor or Packet

    @Test
    void aModemThatWasLeftInPacketIsSwitchedToPactor() throws Exception {
        OneDsp link = new OneDsp(modem.inHostmode());
        link.packet = true;
        driver = driver(link, folder);
        assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), options, prompts, heard).connected());
        assertFalse(link.packet);
        // Before it leaves Hostmode too, or it wouldn't come back at the right prompt.
        assertEquals(List.of("PT", "JHOST0", "PT", "I N0AAA", "#CMSG 0", "I"), sent());
        driver.call("N0XXX", false);
        await("the call", modem::onTheAir);
        assertTrue(driver.abort(AbortWhat.LINK, progress(new ArrayList<>())));
    }

    /** A real PTC-IIe does, and comes back to the usual prompt from there. */
    @Test
    void aModemThatLeavesHostmodeForItsPacketMenuIsBroughtBack() throws Exception {
        Map<String, String> own = modem.settings();
        OneDsp link = new OneDsp(modem);
        link.knowsQuit = true;
        driver = driver(link, folder);
        assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), options, prompts, heard).connected());
        link.packet = true;
        driver.close(false);
        assertFalse(link.packet);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        // And when another program left it there.
        link.packet = true;
        driver = driver(link, folder);
        assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), options, prompts, heard).connected());
        driver.close(false);
        assertEquals(own, modem.settings());
    }

    /**
     * The settings go back at the prompt, so nothing is back then. Nothing else may be typed at the other prompt either.
     * The next connect sees to it, once the modem was switched off and on.
     */
    @Test
    void aModemThatStaysInItsPacketMenu() throws Exception {
        Map<String, String> own = modem.settings();
        OneDsp link = new OneDsp(modem);
        driver = driver(link, folder);
        assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), options, prompts, heard).connected());
        link.packet = true;
        modem.typed.clear();
        driver.close(false);
        assertFalse(modem.isOpen());
        assertEquals(Set.of(""), Set.copyOf(modem.typed));
        assertEquals("N0AAA", modem.get("MYCALL"));
        assertTrue(Files.exists(folder.resolve(RESTORE_FILE)));
        driver = driver(link, folder);
        assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), options, prompts, heard).message().contains("such as Packet"));

        link.packet = false;
        assertTrue(open().connected());
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** It is only there to help, so it must not make connecting fail. */
    @Test
    void aModemThatDoesNotAnswerPt() throws Exception {
        OneDsp link = new OneDsp(modem);
        link.unanswered = "PT";
        driver = driver(link, folder);
        assertEquals(OpenResult.connected("PTC-IIusb 4.0", "N0AAA"), driver.open(OwnCalls.onlyPactor("N0AAA"), options, prompts, heard));
        assertEquals(List.of("PT", "I N0AAA", "#CMSG 0", "I"), sent());
        driver.sendFec("CQ", NORMAL);
        await("the end", () -> heard.only("fec").size() == 1);
        assertEquals(List.of(), heard.only("lost"));
    }

    /**
     * What a modem with one DSP does, in front of the simulated one, which refuses {@code PT}. While it is in Packet, it
     * has no Pactor channel, and leaves Hostmode for its Packet menu. How a real one acts in Packet is a guess.
     */
    private static final class OneDsp extends TestLink {

        private static final String PACKET_PROMPT = "\u0004 \rpac: \u0001";

        private final SimPtc2 modem;
        /** Takes the place of what the simulated modem says. */
        private final ByteArrayOutputStream instead = new ByteArrayOutputStream();
        volatile boolean packet;
        /** To leave its Packet menu, as the manual has it. */
        volatile boolean knowsQuit;
        /** The modem gets this command, but what it answers is lost each time. */
        volatile String unanswered;

        private OneDsp(SimPtc2 modem) {
            this.modem = modem;
        }

        @Override
        public void open(PortSettings where) throws IOException {
            modem.open(where);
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

        /** The driver writes one packet, or one line, at a time. */
        @Override
        public synchronized void write(byte[] data) throws IOException {
            boolean isPacket = data[0] == (byte) 0xAA;
            String command = !isPacket ? new String(data, StandardCharsets.ISO_8859_1)
                    : new String(data, 5, (data[4] & 0xFF) + 1, StandardCharsets.ISO_8859_1);
            boolean hostmode = modem.isInHostmode();
            if (!hostmode && packet && command.strip().equals("QUIT")) {
                packet = !knowsQuit;
                instead.writeBytes((packet ? PACKET_PROMPT : PACKET_PROMPT.replace("pac:", "cmd:"))
                        .getBytes(StandardCharsets.ISO_8859_1));
                return;
            }
            modem.write(data);
            if (command.equals(unanswered)) {
                takeAnswer();
            } else if (isPacket && (command.equals("PT") || packet && command.equals("%T"))) {
                packet &= !command.equals("PT");
                takeAnswer();
                instead.writeBytes(ok(data[2]));
            } else if (!hostmode && packet && !command.equals("\u001E")) {
                takeAnswer();
                instead.writeBytes(PACKET_PROMPT.getBytes(StandardCharsets.ISO_8859_1));
            }
        }

        private void takeAnswer() {
            byte[] piece = new byte[16];
            while (modem.read(piece) > 0) {
                // Nobody gets it.
            }
        }

        @Override
        public synchronized int read(byte[] buffer) {
            if (instead.size() == 0) {
                return modem.read(buffer);
            }
            byte[] answer = instead.toByteArray();
            System.arraycopy(answer, 0, buffer, 0, answer.length);
            instead.reset();
            return answer.length;
        }

        /** Code 0 on this channel. */
        private static byte[] ok(int channel) {
            int crc = 0xFFFF;
            for (int b : new int[] {channel, 0}) {
                crc ^= b;
                for (int bit = 0; bit < 8; bit++) {
                    crc = crc % 2 == 1 ? crc / 2 ^ 0x8408 : crc / 2;
                }
            }
            crc = ~crc;
            return new byte[] {(byte) 0xAA, (byte) 0xAA, (byte) channel, 0, (byte) crc, (byte) (crc >> 8)};
        }
    }

    // ---- other ways a modem can be when it is found

    @Test
    void aModemThatWasJustSwitchedOn() throws Exception {
        modem.fresh();
        assertTrue(open().connected());
        assertEquals(READING + 1, modem.typed.size());
    }

    @Test
    void theSimplestTerminalMode() throws Exception {
        modem.simpleTerminal();
        Map<String, String> own = modem.settings();
        assertEquals(OpenResult.connected("PTC-IIusb 4.0", "N0AAA"), open());
        assertEquals(List.of(), prompts.said);
        assertEquals(15, type.modemsOwn(Ptc2usbModem.PSK_LEVEL));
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

    /** It has a driver of its own. */
    @Test
    void theOtherModelIsNamed() throws Exception {
        modem.model("A");
        OpenResult result = open();
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertEquals("This is a PTC-II. Pick SCS PTC-II under Settings → Modem, then connect.", result.message());
        assertEquals(List.of(), prompts.said);
        assertFalse(modem.isInHostmode());
        assertFalse(Files.exists(folder.resolve(FILES + "settings-backup.1")));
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
        assertEquals(List.of("TXDELAY 4", "TXDELAY", "CWID 4 2", "CWID", "PHASE 3", "PHASE", "MAXERR 100", "MAXERR", "JHOST4"),
                modem.typed.subList(READING, READING + 9));
        assertEquals(List.of("PT", "I N0AAA", "#CMSG 0", "I"), sent());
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
        assertTrue(said.contains("TXDELAY = 4: the PTC-IIusb didn't take it, and has " + own.get("TXDELAY")), said);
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
        crash();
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
        driver.close(false);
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
        assertEquals("PTC-IIusb 4.0, N0CALL", backups.getFirst().modem());
    }

    /** Nobody has seen a real one change a setting in Hostmode yet, so the driver doesn't say that it did. */
    @Test
    void aChangeWhileConnectedCountsFromTheNextConnect() throws Exception {
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        sent();
        for (ModemParameter parameter : parameters().all()) {
            assertFalse(driver.setParameter(parameter.key(), parameter.factory()), parameter.key());
        }
        assertEquals(List.of(), sent());
        parameters().choose(parameter("TXDELAY"), "9");
        parameters().choose(parameter("MAXERR"), "200");
        driver.close(false);
        assertEquals(own, modem.settings());
        assertTrue(open().connected());
        assertEquals("9", modem.get("TXDELAY"));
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

        Map.of("MYCALL", "SCSPTC", "TXDELAY", "4", "CWID", "1  0", "CTEXT", "PTC-IIusb System", "LOCK", "0", "PHASE", "5",
                "SERBAUD", "9600 BD").forEach(modem::set);
        modem.typed.clear();
        modem.commands.clear();
        try (SettingsVisit visit = visit()) {
            assertEquals("PTC-IIusb 4.0, SCSPTC", visit.modem());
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

    /** A real one did, right behind an answer, and that connect failed. */
    @Test
    void aModemThatReportsItsStatusInBetween() throws Exception {
        modem.reportsStatus();
        Map<String, String> own = modem.settings();
        assertEquals(OpenResult.connected("PTC-IIusb 4.0", "N0AAA"), open());
        assertEquals(15, type.modemsOwn(Ptc2usbModem.PSK_LEVEL));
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
        assertEquals(List.of("confirm Another modem: "), prompts.said);
        assertFalse(modem.isInHostmode());
        assertEquals(List.of(), modem.commands);
        driver = driver(modem, folder);
        assertEquals(OpenResult.connected("PTC-IInet 4.0", "N0AAA"),
                driver.open(OwnCalls.onlyPactor("N0AAA"), options, new RecordingPrompts(true), heard));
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
        assertTrue(result.message().startsWith("No answer from a PTC-IIusb"), result.message());
        assertTrue(result.message().contains(" at 115200 8N1."), result.message());
        assertTrue(result.message().contains("USB Serial Port"), result.message());
        assertFalse(driver.isOpen());
    }

    /** The modem makes its own port, so there is none while it is off. */
    @Test
    void aPortThatIsNotThere() throws Exception {
        driver = driver(new TestLink() {
            @Override
            public void open(PortSettings where) throws IOException {
                throw new IOException("COM port not found: " + where.port());
            }

            @Override
            public void close() {
            }

            @Override
            public boolean isOpen() {
                return false;
            }

            @Override
            public void write(byte[] data) throws IOException {
                throw new IOException("Not open");
            }

            @Override
            public int read(byte[] buffer) {
                return -1;
            }

            @Override
            public String portName() {
                return "";
            }
        }, folder);
        options.set(Ptc2usbModem.PORT.port, "COM5");
        OpenResult result = driver.open(OwnCalls.onlyPactor("N0AAA"), options, prompts, heard);
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().startsWith("COM port not found: COM5\n"), result.message());
        assertTrue(result.message().contains("USB driver"), result.message());
    }

    @Test
    void aModemInAnotherMenuIsLeftAlone() throws Exception {
        modem.elsewhere();
        OpenResult result = open();
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().contains("not with the PTC-IIusb's prompt"), result.message());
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

    /** The real one shows a call as standby, so the first version of the driver left Hostmode in the middle of it. */
    @Test
    void aCallIsEndedBeforeLeavingHostmode() throws Exception {
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        driver.call("N0XXX", false);
        await("the call", modem::onTheAir);
        assertEquals("calling", driver.linkState().modeName());
        assertEquals("The PTC-IIusb is still busy.",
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
        options.set(Ptc2usbModem.PORT.port, "COM13");
        assertNull(type.notReady(options));
        options.set(Ptc2usbModem.PSK_LEVEL, 3001);
        assertTrue(type.notReady(options).startsWith("PSK audio level (mV) must be 30 to 3000"));
        options.set(Ptc2usbModem.PSK_LEVEL, 3000);
        options.set(Ptc2usbModem.FSK_LEVEL, 29);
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

    /** Cut short while what the crash left behind goes back, or right after. */
    @Test
    void cancellingWhileThatGoesBackForgetsNothing() throws Exception {
        for (String last : List.of("SERBAUD\r", "PSKAMPL 15", "%T", "#CMSG 0")) {
            Map<String, String> own = modem.settings();
            options.set(Ptc2usbModem.PSK_LEVEL, 140);
            assertTrue(open().connected());
            modem.close();
            await("the loss", () -> heard.only("lost").size() == 1);
            driver.close(false);
            heard.events.clear();

            // Not wanted any more, so only what the crash left behind tells what the modem's own was.
            options.set(Ptc2usbModem.PSK_LEVEL, null);
            modem.typed.clear();
            AtomicBoolean cancelled = new AtomicBoolean();
            SerialByteListener cancel = (transmit, data, offset, length) -> {
                boolean read = modem.typed.contains("SERBAUD") || last.startsWith("SERBAUD");
                if (transmit && read && new String(data, StandardCharsets.ISO_8859_1).contains(last)
                        && cancelled.compareAndSet(false, true)) {
                    Thread.currentThread().interrupt();
                }
            };
            modem.addByteListener(cancel);
            assertThrows(InterruptedException.class, this::open, last);
            modem.removeByteListener(cancel);
            assertEquals(own, modem.settings(), last);
            assertFalse(modem.isInHostmode());
            assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        }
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
        assertTrue(heard.only("lost").getFirst().contains("plugged in"), heard.only("lost").getFirst());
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

    /** The modem would take the next command for a repeat of the one it did carry out, and do nothing. */
    @Test
    void theCommandAfterOneWithoutAnAnswerIsCarriedOut() throws Exception {
        OneDsp link = new OneDsp(modem);
        driver = driver(link, folder);
        assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), options, prompts, heard).connected());
        sent();
        link.unanswered = "#CWID 1";
        assertThrows(IOException.class, () -> driver.macroCommand("#CWID 1"));
        driver.macroCommand("#CWID 2");
        assertEquals(List.of("#CWID 1", "#CWID 2"), sent());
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
        SimPtc2 theirModem = new SimPtc2(air[1]).model("E");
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

    /** The simulated modem would send its own text and take the link, as the manual says the real one does. */
    @Test
    void beingCalledDoesNotSendTheModemsOwnText() throws Exception {
        SimPtc2 theirModem = new SimPtc2(air[1]).model("E");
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
        for (String refused : List.of("JHOST0", "#RESTART", "PSKA 100")) {
            assertThrows(IOException.class, () -> driver.macroCommand(refused), refused);
            assertThrows(IOException.class, () -> driver.sendTyped(List.of(refused)), refused);
        }
        assertEquals("stay", assertThrows(IOException.class, () -> driver.macroCommand("jhost0")).getMessage()
                .replaceAll(".*(stay).*", "$1"));
        assertEquals(List.of(), sent());
        assertTrue(modem.isInHostmode());
    }
}

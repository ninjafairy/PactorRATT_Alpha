package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.serial.PortSettings;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * A simulated HAL DXP38, to try its driver without a modem. <b>It proves nothing about a real one</b>: nobody has
 * recorded one yet, so all of it comes from HAL's document E2005 Rev. D. The numbers of sections are its.
 *
 * <p>Where that leaves something open, this modem does what is hardest on a driver:
 * <ul>
 * <li>Text waits in the input buffer until it can be sent, and every command behind it waits too, also Immediate
 *     Abort (2.4 has one buffer for both). {@link #immediate} is the other way to read it.
 * <li>It starts in CLOVER mode, and refuses what is "FSK only" there.
 * <li>{@code $8024} answers an abort even when there was nothing to abort.
 * <li>Text that is still in the input when a link ends stays there, and would go to the next station.
 * <li>The stream switch comes before all received text, though nothing is echoed (3.7).
 * </ul>
 *
 * <p>It uses the same messages on the air as {@link SimTnc} and {@link SimPtc2}, so it can be linked with both. The
 * link itself is made up, and much faster than Pactor.
 */
final class SimDxp38 extends TestLink {

    private static final int TICK_MS = 50;
    /** For real, a cycle takes 1.25 s. */
    private static final int CYCLE_MS = 200;
    private static final int CALL_TIMEOUT_MS = 6_000;
    private static final int LINK_TIMEOUT_MS = 4_000;
    /** What fits into a data block at 200 baud. */
    private static final int BLOCK = 20;
    /** From switching it on until the tests are done (2.7). */
    private static final int BOOT_MS = 700;

    /** Flow control in FSK modes (2.4). */
    private static final int CTS_OFF_AT = 3;
    private static final int CTS_ON_AT = 1;
    private static final int INPUT_LENGTH = 1024;
    /** DTR off for longer empties the input (2.2). */
    private static final int DTR_CLEARS_MS = 250;
    /** More text than this in the input means that a driver doesn't look at CTS. */
    private static final int TOO_MUCH_TEXT = 8;

    // $807A
    private static final int IDLE = 0x00;
    private static final int TFC = 0x01;
    private static final int PHS = 0x04;
    private static final int SPEED_100 = 0x08;
    private static final int STANDBY_LISTEN = 0x0C;
    private static final int STANDBY_ONLY = 0x0D;
    private static final int ISS = 0x0E;
    private static final int IRS = 0x0F;
    private static final int FEC_TX = 0x14;

    // $807F
    private static final int UNKNOWN_COMMAND = 0x30;
    private static final int BAD_VALUE = 0x31;
    private static final int NOT_WHILE_LINKED = 0x32;
    private static final int WRONG_MODE = 0x34;
    private static final int WRONG_CODE = 0x35;

    /** Resets, the file loader, the EEPROM, the port's speed, AT commands, the second port. */
    private static final Set<Integer> NEVER = Set.of(0x00, 0x01, 0x03, 0x08, 0x09, 0x0F, 0x33, 0x34, 0x69, 0x6A, 0x6B,
            0x6C, 0x6D, 0x6F, 0x96);
    /** These transmit, or lead to something that does, and none of them is P-MODE. */
    private static final Set<Integer> NOT_PACTOR = Set.of(0x04, 0x0A, 0x0B, 0x0D, 0x0E, 0x10, 0x11, 0x12, 0x14, 0x15,
            0x16, 0x17, 0x18, 0x1D, 0x1F, 0x80, 0x81, 0x82, 0x85, 0x86, 0x8B, 0x8C, 0x8D, 0x8E, 0x8F);

    private enum Mode { OTHER, STANDBY, CALLING, LINKED, FEC }

    /** One entry in the input: a character, or the second half of a command word. */
    private record Word(boolean command, int value, int session) {
    }

    private final SimAir air;
    private final LinkedBlockingQueue<byte[]> toHost = new LinkedBlockingQueue<>();
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "sim-dxp38");
        t.setDaemon(true);
        return t;
    });

    // ---- what a test can look at

    /** Every command it carried out or refused, such as {@code 8019 N0BBB}, and {@code text ...}. Without polls. */
    private final List<String> commands = new ArrayList<>();
    /** The last of them is text that may still go on. */
    private boolean textOpen;
    /** Anything a driver must never do. */
    final List<String> wrong = new CopyOnWriteArrayList<>();
    /** How often DTR emptied the input. */
    volatile int cleared;

    // ---- how it is

    private volatile boolean open;
    private PortSettings where;
    private byte[] unread = new byte[0];
    private boolean on = true;
    private boolean booting;
    private boolean noListen;
    private boolean immediate;
    private boolean echoesAnyway;
    private boolean noCtsWire;
    private boolean noLights;
    private int fecStatus = FEC_TX;
    private int unitStatus = 0x0A;
    private int product = 0x3800;
    private final Set<Integer> unknown = new HashSet<>();
    private final Set<Integer> ignored = new HashSet<>();
    private boolean jammed;
    private boolean repeatsValues;
    private boolean refusesTones;
    /** Words behind a command that was refused at once. They act as commands, but no driver sent them as such. */
    private int stray;
    private volatile int mostAtOnce = 5;
    private volatile int pauseMs;
    private final List<Integer> lost = new ArrayList<>();
    private int ctsLateMs;

    // ---- the input

    private final Deque<Word> input = new ArrayDeque<>();
    private int escape;
    private boolean cts = true;
    private long ctsChanged;
    private boolean dtr = true;
    private int dtrTimes;
    /** The command whose arguments are still coming, or -1. */
    private int command = -1;
    private final StringBuilder arguments = new StringBuilder();

    // ---- the modem

    private boolean fsk;
    private boolean pMode;
    /** Of each ON/OFF pair, by the number of its ON command. Those that aren't here have their default. */
    private final Map<Integer, Boolean> options = new HashMap<>();
    private final Map<Integer, Integer> values = new HashMap<>();
    private String mycall = "";
    /** In Hz. 3.4 has two pairs as default. This is the one that isn't right for P-MODE. */
    private int mark = 2125;
    private int space = 2295;

    private Mode mode = Mode.OTHER;
    private int session;
    /** When the last link or FEC ended, and how many characters may still come after that: one piece. */
    private long ended;
    private int onItsWay;
    private int status = -1;
    private boolean sending;
    private String called;
    private boolean longPath;
    private long callEnds;
    private String peer;
    private long lastHeard;
    private long nextCycle;
    private long fecBusy;
    private final StringBuilder block = new StringBuilder();
    private boolean overWanted;
    private boolean endWanted;
    private boolean takeWanted;

    SimDxp38(SimAir air) {
        this.air = air;
        air.listen(this::heard);
        clock.scheduleAtFixedRate(this::tick, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS);
    }

    // ---- set up by a test

    /** As E2005 Rev. D has it: {@code $8048} and {@code $8058} were removed. */
    synchronized SimDxp38 withoutListen() {
        noListen = true;
        return this;
    }

    /** Doesn't know this command. */
    synchronized SimDxp38 lacks(int code) {
        unknown.add(code);
        return this;
    }

    /** Confirms a command together with its value or callsign. The example (4.7) has only the command. */
    synchronized SimDxp38 repeatsValues() {
        repeatsValues = true;
        return this;
    }

    /**
     * Refuses {@code $80EC} as soon as it comes, and takes its four values for commands. Two of them are a software
     * reset. Its tones are right for P-MODE by themselves, or it could do nothing.
     */
    synchronized SimDxp38 refusesTonesAtOnce() {
        refusesTones = true;
        return this;
    }

    /** Repeats this command, and does nothing. */
    synchronized SimDxp38 ignores(int code) {
        ignored.add(code);
        return this;
    }

    /** It does again what it ignored. */
    synchronized void heeds(int code) {
        ignored.remove(code);
    }

    volatile int callTimeoutMs = CALL_TIMEOUT_MS;

    /** As when the other station can't be heard any more: no block goes out, so nothing leaves the input either. */
    synchronized void jam(boolean now) {
        jammed = now;
    }

    /** As another program left it: in P-MODE already. */
    synchronized SimDxp38 inPMode() {
        fsk = true;
        pMode = true;
        mode = Mode.STANDBY;
        return this;
    }

    /** Acts on Immediate Abort, Forced OVER and Forced END at once, whatever is waiting in front of them. */
    synchronized SimDxp38 immediate() {
        immediate = true;
        return this;
    }

    /** Echoes what it sends, whatever it was told. */
    synchronized SimDxp38 echoesAnyway() {
        echoesAnyway = true;
        return this;
    }

    /** What it says when it sends FEC. The table (3.5) has 14, the example (4.8) has 12. */
    synchronized SimDxp38 fecStatus(int value) {
        fecStatus = value;
        return this;
    }

    /** Never says what its lights show. */
    synchronized SimDxp38 withoutLights() {
        noLights = true;
        return this;
    }

    synchronized SimDxp38 unitStatus(int value) {
        unitStatus = value;
        return this;
    }

    synchronized SimDxp38 product(int id) {
        product = id;
        return this;
    }

    /** The cable has no wire for it, so the computer sees it off. */
    synchronized SimDxp38 withoutCtsWire() {
        noCtsWire = true;
        return this;
    }

    /** As a USB adapter does it. */
    synchronized SimDxp38 ctsLate(int ms) {
        ctsLateMs = ms;
        return this;
    }

    /** Each byte to the computer comes on its own, this long after the last. */
    void slowly(int ms) {
        mostAtOnce = 1;
        pauseMs = ms;
    }

    /** The next report that starts with this word never arrives. */
    void lose(int code) {
        synchronized (lost) {
            lost.add(code);
        }
    }

    synchronized void switchOff() {
        on = false;
        booting = false;
        input.clear();
        toHost.clear();
        cts(false);
    }

    /** With everything at its default, once its tests are done. */
    synchronized void switchOn() {
        powerUp();
        booting = true;
        clock.schedule(() -> {
            synchronized (this) {
                booting = false;
                on = true;
                cts(true);
                toHost.add(new byte[] {'@'});
                say(0x09);
            }
        }, BOOT_MS, TimeUnit.MILLISECONDS);
    }

    /** It resets by itself. */
    synchronized void reset() {
        powerUp();
        say(0x09);
    }

    private void powerUp() {
        input.clear();
        escape = 0;
        command = -1;
        defaults();
    }

    /** What a software reset does too (3.1, {@code $8008}). */
    private void defaults() {
        fsk = false;
        pMode = false;
        options.clear();
        values.clear();
        mycall = "";
        mark = 2125;
        space = 2295;
        mode = Mode.OTHER;
        status = -1;
        peer = null;
        block.setLength(0);
    }

    /** As another program left it when it crashed: in P-MODE, and calling someone. */
    synchronized SimDxp38 leftCalling() {
        inPMode();
        mycall = "N0ZZZ";
        startCall("N0YYY", false);
        return this;
    }

    /** What another program sent just before it crashed. */
    synchronized SimDxp38 leftInInput(int... bytes) {
        for (int b : bytes) {
            arrived(b);
        }
        // That was the other program's doing.
        wrong.clear();
        return this;
    }

    // ---- asked by a test

    /** What it was sent since the last time. */
    synchronized List<String> sent() {
        List<String> sent = List.copyOf(commands);
        commands.clear();
        textOpen = false;
        return sent;
    }

    /** Of an ON/OFF pair. @param code either of its commands */
    synchronized boolean isOn(int code) {
        return option(code | 0x10);
    }

    /** What a command with a value set, or -1. */
    synchronized int value(int code) {
        return values.getOrDefault(code, -1);
    }

    synchronized String mycall() {
        return mycall;
    }

    synchronized boolean onTheAir() {
        return mode == Mode.CALLING || mode == Mode.LINKED || mode == Mode.FEC;
    }

    synchronized boolean inStandby() {
        return mode == Mode.STANDBY;
    }

    /** Characters that wait in its input. */
    synchronized int textWaiting() {
        return (int) input.stream().filter(word -> !word.command()).count();
    }

    // ---- the serial side

    @Override
    public synchronized void open(PortSettings settings) {
        toHost.clear();
        unread = new byte[0];
        where = settings;
        open = true;
        setDtr(true);
    }

    @Override
    public synchronized void close() {
        if (open) {
            open = false;
            setDtr(false);
        }
    }

    @Override
    public boolean isOpen() {
        return open;
    }

    @Override
    public String portName() {
        return "SIM";
    }

    /** With the computer's own flow control, each byte waits for CTS, as on a real port. */
    @Override
    public void write(byte[] data) throws IOException {
        if (!open) {
            throw new IOException("Not open");
        }
        tell(true, data, data.length);
        for (byte b : data) {
            while (where.flowControl().equals("RTS_CTS") && !clearToSend()) {
                try {
                    Thread.sleep(5);
                } catch (InterruptedException e) {
                    // A real port isn't cut short either.
                    Thread.currentThread().interrupt();
                }
                if (!open) {
                    throw new IOException("Short write");
                }
            }
            synchronized (this) {
                if (on && where.baud() == 9600) {
                    arrived(b & 0xFF);
                } else if (booting && "TtLl".indexOf(b & 0xFF) >= 0) {
                    wrong.add("a letter during its tests, which starts a menu (2.7)");
                }
            }
        }
        synchronized (this) {
            background();
        }
    }

    @Override
    public synchronized boolean clearToSend() {
        if (noCtsWire) {
            return false;
        }
        return now() - ctsChanged < ctsLateMs ? !cts : cts;
    }

    private void cts(boolean now) {
        if (cts != now) {
            cts = now;
            ctsChanged = now();
        }
    }

    @Override
    public synchronized void dataTerminalReady(boolean ready) {
        setDtr(ready);
    }

    private void setDtr(boolean ready) {
        dtr = ready;
        int change = ++dtrTimes;
        if (!ready) {
            clock.schedule(() -> {
                synchronized (this) {
                    if (!dtr && dtrTimes == change) {
                        input.clear();
                        command = -1;
                        cts(on);
                        cleared++;
                    }
                }
            }, DTR_CLEARS_MS, TimeUnit.MILLISECONDS);
        }
    }

    /** Not cut short by an interrupt, as a real port isn't. */
    @Override
    public int read(byte[] buf) {
        if (!open) {
            return -1;
        }
        if (unread.length == 0) {
            byte[] next = toHost.poll();
            if (next == null) {
                boolean interrupted = Thread.interrupted();
                try {
                    next = toHost.poll(20, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    interrupted = true;
                }
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            if (next == null) {
                return 0;
            }
            unread = next;
        }
        if (pauseMs > 0) {
            try {
                Thread.sleep(pauseMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        int n = Math.min(Math.min(buf.length, mostAtOnce), unread.length);
        System.arraycopy(unread, 0, buf, 0, n);
        unread = Arrays.copyOfRange(unread, n, unread.length);
        tell(false, buf, n);
        return n;
    }

    /** Words that start with {@code $80}. @param halves the second half of each */
    private void say(int... halves) {
        synchronized (lost) {
            if (lost.remove((Integer) halves[0])) {
                return;
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int half : halves) {
            out.write(0x80);
            out.write(half);
        }
        toHost.add(out.toByteArray());
    }

    /** Repeats a command that has something behind it. */
    private void confirm(int code, String with, boolean ended) {
        if (repeatsValues) {
            sayCall(code, with, ended);
        } else {
            say(code);
        }
    }

    private void sayCall(int code, String call) {
        sayCall(code, call, true);
    }

    private void sayCall(int code, String call, boolean ended) {
        int[] halves = new int[call.length() + (ended ? 2 : 1)];
        halves[0] = code;
        for (int i = 0; i < call.length(); i++) {
            halves[i + 1] = call.charAt(i);
        }
        say(halves);
    }

    /** @param stream 30 for received text, 31 for the echo */
    private void sayText(int stream, byte[] text) {
        say(stream);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte b : text) {
            if (b == (byte) 0x80 || b == (byte) 0x81) {
                out.write(0x81);
            }
            out.write(b);
        }
        toHost.add(out.toByteArray());
    }

    private void refuse(int code, int why) {
        say(0x7F, code, why);
    }

    // ---- its input: the interrupt routine puts words in, the background routine takes them out

    private void arrived(int b) {
        if (escape == 0x80) {
            escape = 0;
            if (immediate && command < 0 && (b == 0x06 || b == 0x87 || b == 0x88)) {
                carryOut(b, "");
                return;
            }
            put(new Word(true, b, session));
        } else if (escape == 0x81) {
            escape = 0;
            put(new Word(false, b, session));
        } else if (b == 0x80 || b == 0x81) {
            escape = b;
        } else {
            put(new Word(false, b, session));
        }
    }

    /** The link can end while the computer writes its next piece of text, before it can know. */
    private boolean onItsWayAsTheLinkEnded() {
        return onItsWay-- > 0 && System.nanoTime() - ended < 500_000_000L;
    }

    private void put(Word word) {
        if (!word.command()) {
            if (mode != Mode.LINKED && mode != Mode.FEC && !onItsWayAsTheLinkEnded()) {
                wrong.add("text without a link or FEC: " + (char) word.value());
            } else if (textWaiting() >= TOO_MUCH_TEXT) {
                wrong.add("text while CTS was off");
            }
        }
        if (input.size() < INPUT_LENGTH) {
            input.add(word);
        } else {
            wrong.add("its input ran over");
        }
        if (input.size() >= CTS_OFF_AT) {
            cts(false);
        }
        // It is fast enough to take each command as it comes.
        if (word.command()) {
            background();
        }
    }

    private Word take() {
        Word word = input.removeFirst();
        if (input.size() <= CTS_ON_AT) {
            cts(true);
        }
        return word;
    }

    private void background() {
        while (on && !input.isEmpty()) {
            Word next = input.peek();
            if (command >= 0) {
                take();
                if (!next.command()) {
                    wrong.add("text in the middle of command " + shown(command));
                    command = -1;
                } else {
                    argument(next.value());
                }
            } else if (next.command()) {
                take();
                command = next.value();
                arguments.setLength(0);
                if (command == 0xEC && refusesTones) {
                    command = -1;
                    note(0xEC, "");
                    refuse(0xEC, UNKNOWN_COMMAND);
                    stray = 4;
                    continue;
                }
                if (isWhole()) {
                    finishCommand();
                }
            } else {
                boolean mayGo = mode == Mode.LINKED && sending || mode == Mode.FEC;
                if (!mayGo || overWanted || endWanted || block.length() >= BLOCK) {
                    // It stays, and so does everything behind it.
                    return;
                }
                take();
                if (next.session() != session) {
                    wrong.add("text of an earlier link went out: " + (char) next.value());
                }
                block.append((char) next.value());
                noteText((char) next.value());
                if (mode == Mode.LINKED && option(0xDC) && block.toString().endsWith("+?")) {
                    // 3.3, $80DC: then these two hand the link over.
                    block.setLength(block.length() - 2);
                    overWanted = true;
                }
            }
        }
    }

    private void argument(int half) {
        arguments.append((char) half);
        if (isWhole()) {
            finishCommand();
        }
    }

    /** What follows each command (3.2 and 3.4). */
    private boolean isWhole() {
        return switch (command) {
            case 0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17, 0x18, 0x19, 0x1A, 0x1C, 0x1D, 0x1E, 0x1F,
                    0x90, 0x91, 0x92, 0x93, 0x94 -> arguments.toString().endsWith("\0");
            case 0x96, 0x97, 0xEC -> arguments.length() == 4;
            case 0x60, 0x61, 0x62, 0x63, 0x64, 0x65, 0x66, 0x67, 0x68, 0x69, 0x6A, 0x6B, 0x6C, 0x6D, 0x6F ->
                    arguments.length() == 1;
            case 0xFE, 0xFF -> arguments.length() == 2;
            default -> (command < 0xE0 || command > 0xF8) || arguments.length() == 1;
        };
    }

    private void finishCommand() {
        int code = command;
        command = -1;
        String with = arguments.toString();
        carryOut(code, with.endsWith("\0") && code < 0xE0 ? with.substring(0, with.length() - 1) : with);
    }

    private static String shown(int code) {
        return String.format("80%02X", code);
    }

    private void noteText(char c) {
        if (textOpen) {
            commands.set(commands.size() - 1, commands.getLast() + c);
        } else {
            commands.add("text " + c);
            textOpen = true;
        }
    }

    private void note(int code, String with) {
        textOpen = false;
        commands.add(shown(code) + (with.isEmpty() ? "" : " " + (code == 0xEC ? hertz(with, 0) + " " + hertz(with, 2)
                : code >= 0xE0 ? "" + (int) with.charAt(0) : with)));
    }

    // ---- what the commands do (chapter 3)

    private static boolean isFskOnly(int code) {
        return code == 0x0C || code >= 0x16 && code <= 0x1D || code >= 0x81 && code < 0xA0 && code != 0x84
                || code >= 0xC0;
    }

    private static int hertz(String with, int at) {
        return with.charAt(at) << 8 | with.charAt(at + 1);
    }

    /** With another shift, no Pactor station could read it. */
    private void checkShift() {
        if (space - mark != 200 && !refusesTones && !unknown.contains(0xEC)) {
            wrong.add("P-MODE with a shift of " + (space - mark) + " Hz");
        }
    }

    private void carryOut(int code, String with) {
        if (code != 0x7D) {
            note(code, with);
        }
        if (stray > 0) {
            stray--;
            if (code == 0x08) {
                defaults();
                say(code);
            } else {
                refuse(code, UNKNOWN_COMMAND);
            }
            return;
        }
        if (NEVER.contains(code)) {
            wrong.add("never to be sent: " + shown(code));
            return;
        }
        if (NOT_PACTOR.contains(code)) {
            wrong.add("not P-MODE: " + shown(code));
        }
        if (unknown.contains(code) || noListen && (code == 0x48 || code == 0x58)) {
            refuse(code, UNKNOWN_COMMAND);
            return;
        }
        if (!fsk && isFskOnly(code)) {
            refuse(code, WRONG_MODE);
            return;
        }
        if (ignored.contains(code)) {
            say(code);
            return;
        }
        switch (code) {
            case 0x02 -> say(code, unitStatus);
            case 0x05 -> say(code);
            case 0x06 -> {
                say(code);
                if (onTheAir()) {
                    rest(true);
                } else {
                    say(0x24, 0x00);
                }
            }
            case 0x07 -> {
                say(code);
                endWanted = mode == Mode.LINKED || mode == Mode.FEC;
            }
            case 0x0C -> {
                say(code);
                overWanted = mode == Mode.LINKED && sending;
            }
            case 0x87 -> {
                say(code);
                takeWanted = mode == Mode.LINKED && !sending;
            }
            case 0x88 -> {
                say(code);
                if (mode == Mode.LINKED && !sending) {
                    onAir("DISC", peer, "");
                    say(0x23, 0x00);
                    rest(false);
                }
            }
            case 0x13 -> {
                if (isCall(code, with)) {
                    mycall = with.toUpperCase(Locale.ROOT);
                    confirm(code, with, true);
                }
            }
            case 0x19, 0x1A -> {
                if (!isCall(code, with)) {
                    return;
                }
                if (mode == Mode.LINKED || mode == Mode.CALLING || mode == Mode.FEC) {
                    refuse(code, NOT_WHILE_LINKED);
                } else if (!pMode) {
                    refuse(code, WRONG_CODE);
                } else {
                    confirm(code, with, true);
                    checkShift();
                    startCall(with.toUpperCase(Locale.ROOT), code == 0x1A);
                }
            }
            case 0x1C -> {
                if (!pMode) {
                    refuse(code, WRONG_CODE);
                } else if (mode != Mode.STANDBY) {
                    refuse(code, NOT_WHILE_LINKED);
                } else {
                    confirm(code, "", true);
                    checkShift();
                    begin(Mode.FEC);
                    status(fecStatus);
                }
            }
            case 0x83 -> {
                say(code);
                pMode = true;
                if (onTheAir()) {
                    wrong.add("standby selected while on the air");
                }
                mode = Mode.STANDBY;
                status(standby());
            }
            case 0x84 -> {
                say(code);
                if (!fsk) {
                    fsk = true;
                    pMode = false;
                    mode = Mode.OTHER;
                    // RTTY, which is what it had last. Noise prints as text there.
                    status(0x07);
                    sayText(0x30, "RYRY".getBytes(StandardCharsets.US_ASCII));
                }
            }
            case 0xEC -> {
                if (Math.min(hertz(with, 0), hertz(with, 2)) < 300 || Math.max(hertz(with, 0), hertz(with, 2)) > 3000) {
                    refuse(code, BAD_VALUE);
                } else {
                    mark = hertz(with, 0);
                    space = hertz(with, 2);
                    confirm(code, with, false);
                }
            }
            case 0x76, 0x77, 0x78 -> say(code, 1, 0);
            case 0x7B -> say(code, product >> 8, product & 0xFF);
            case 0x7C -> say(code, input.size() >> 8, input.size() & 0xFF);
            case 0x7D -> {
                if (!noLights) {
                    say(code, lights());
                }
            }
            case 0xA0 -> say(code, 0, 2);
            default -> setting(code, with);
        }
    }

    private void setting(int code, String with) {
        int row = code & 0xF0;
        if (code >= 0xE0 && !with.isEmpty()) {
            int value = with.charAt(0);
            if (code == 0xF6 && value > 1 || code == 0xF0 && value > 2) {
                refuse(code, BAD_VALUE);
                return;
            }
            values.put(code, value);
            confirm(code, with, false);
        } else if (row == 0x40 || row == 0x50 || row == 0xC0 || row == 0xD0) {
            options.put(code | 0x10, (code & 0x10) != 0);
            say(code);
            if ((code | 0x10) == 0x58 && mode == Mode.STANDBY) {
                status(standby());
            }
        } else {
            refuse(code, UNKNOWN_COMMAND);
        }
    }

    /** With the defaults of 3.3. @param on the number of the pair's ON command */
    private boolean option(int on) {
        return options.getOrDefault(on, switch (on) {
            case 0x51, 0x53, 0x55, 0x56, 0x58, 0x59, 0x5D, 0x5E, 0xD1, 0xD2, 0xD5, 0xDD -> false;
            default -> true;
        });
    }

    private boolean isCall(int code, String call) {
        boolean fine = call.matches("[\\x20-\\x5F\\x61-\\x7A]{1,8}");
        if (!fine) {
            refuse(code, BAD_VALUE);
        }
        return fine;
    }

    private int standby() {
        return option(0x58) ? STANDBY_LISTEN : STANDBY_ONLY;
    }

    /** Only when it changes (3.5). */
    private void status(int now) {
        if (status != now) {
            status = now;
            say(0x7A, now);
        }
    }

    /** STBY, CALL, LINK, ERROR, TX, RX, from bit 5 down (3.5). */
    private int lights() {
        return switch (mode) {
            case OTHER -> 0x01;
            case STANDBY -> 0x20;
            case CALLING -> 0x12;
            case LINKED -> 0x08 | (sending ? 0x02 : 0x01);
            case FEC -> 0x02;
        };
    }

    // ---- on the air

    private void begin(Mode next) {
        mode = next;
        session++;
        sending = true;
        block.setLength(0);
        overWanted = false;
        endWanted = false;
        takeWanted = false;
        nextCycle = now() + CYCLE_MS;
    }

    private void startCall(String to, boolean lp) {
        begin(Mode.CALLING);
        called = to;
        longPath = lp;
        callEnds = now() + callTimeoutMs;
        status(PHS);
    }

    /** Back to standby. @param failed it also says {@code $8024} */
    private void rest(boolean failed) {
        if (mode == Mode.LINKED || mode == Mode.FEC) {
            ended = System.nanoTime();
            onItsWay = 3;
        }
        mode = Mode.STANDBY;
        session++;
        peer = null;
        sending = false;
        block.setLength(0);
        overWanted = false;
        endWanted = false;
        takeWanted = false;
        if (failed) {
            say(0x24, 0x00);
        }
        status(standby());
    }

    private synchronized void tick() {
        long now = now();
        if (!on) {
            return;
        }
        if (mode == Mode.CALLING && now >= callEnds || mode == Mode.LINKED && now - lastHeard > LINK_TIMEOUT_MS) {
            rest(true);
        }
        if (now >= nextCycle) {
            nextCycle = now + CYCLE_MS;
            switch (mode) {
                case CALLING -> onAir("CALL", called, longPath ? "1" : "0");
                case LINKED -> linkCycle();
                case FEC -> fecCycle();
                default -> {
                }
            }
        }
        background();
    }

    private void linkCycle() {
        if (jammed) {
            // It still hears the other station now and then, or the link would be over.
            lastHeard = now();
        } else if (takeWanted) {
            takeWanted = false;
            sending = true;
            onAir("SEIZE", peer, "");
            status(ISS);
        } else if (!sending) {
            onAir("HERE", peer, "");
        } else if (!block.isEmpty()) {
            status(TFC);
            onAir("DATA", peer, sendBlock());
        } else if (overWanted) {
            overWanted = false;
            sending = false;
            onAir("OVER", peer, "");
            status(IRS);
        } else if (endWanted) {
            onAir("DISC", peer, "");
            say(0x23, 0x00);
            rest(false);
        } else {
            onAir("HERE", peer, "");
            status(IDLE);
        }
    }

    private void fecCycle() {
        if (jammed || now() < fecBusy) {
            return;
        }
        if (!block.isEmpty()) {
            fecBusy = now() + (long) CYCLE_MS * Math.max(1, values.getOrDefault(0xF7, 2)) / 2;
            onAir("FEC", "*", sendBlock());
        } else if (endWanted) {
            rest(false);
        }
    }

    /** Echoes the block as it is made ready (3.3, {@code $8059}). */
    private String sendBlock() {
        byte[] text = block.toString().getBytes(StandardCharsets.ISO_8859_1);
        block.setLength(0);
        if (echoesAnyway || option(0x59)) {
            sayText(0x31, text);
        }
        return HexFormat.of().formatHex(text);
    }

    /** With PTT off (3.3, {@code $80CA}), nobody hears it. */
    private void onAir(String what, String to, String body) {
        if (option(0xDA)) {
            air.send(what + "\t" + mycall + "\t" + to + "\t" + body);
        }
    }

    private void received(String hex) {
        sayText(0x30, HexFormat.of().parseHex(hex));
    }

    private synchronized void heard(String message) {
        String[] part = message.split("\t", -1);
        String what = part[0];
        String from = part[1];
        String to = part[2];
        String body = part[3];
        if (!on || !pMode) {
            return;
        }
        if (mode == Mode.STANDBY && option(0x58) && !to.equals(mycall) && (what.equals("FEC") || what.equals("DATA"))) {
            say(0x2E, what.equals("FEC") ? 0x05 : 0x04, 0x00);
            received(body);
        }
        if (!to.equals(mycall)) {
            return;
        }
        if (what.equals("CALL")) {
            if (mode == Mode.STANDBY) {
                say(0x2D, 0x04, 0x00);
                if (option(0x52)) {
                    longPath = body.equals("1");
                    link(from, false);
                }
            }
            if (from.equals(peer)) {
                onAir("ANSWER", from, "");
            }
        } else if (what.equals("ANSWER") && mode == Mode.CALLING && from.equals(called)) {
            link(from, true);
        } else if (from.equals(peer)) {
            lastHeard = now();
            switch (what) {
                case "DATA" -> {
                    status(TFC);
                    received(body);
                }
                case "OVER" -> {
                    sending = true;
                    status(ISS);
                }
                case "SEIZE" -> {
                    sending = false;
                    status(IRS);
                }
                case "DISC" -> {
                    say(0x23, 0x00);
                    rest(false);
                }
                default -> status(sending ? status : IDLE);
            }
            background();
        }
    }

    private void link(String with, boolean caller) {
        checkShift();
        begin(Mode.LINKED);
        peer = with;
        sending = caller;
        lastHeard = now();
        sayCall(0x2B, with);
        status(caller ? ISS : IRS);
        status(SPEED_100);
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }
}

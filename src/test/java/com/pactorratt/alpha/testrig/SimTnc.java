package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.serial.PortSettings;
import com.pactorratt.alpha.modem.pk232.HostFrameCodec;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * A pretend PK-232, for trying the test rig without hardware. Replies follow the formats in
 * {@code docs/OPmodeResponse.md} and {@code project_brief.md}, but the link itself is made up and much
 * faster than Pactor.
 *
 * <p><b>It proves nothing about a real TNC.</b> The runner refuses to save a baseline from it.
 */
final class SimTnc extends TestLink {

    private static final int STANDBY = 0x30;
    private static final int PHASING = 0x31;
    private static final int CHANGEOVER = 0x32;
    private static final int IDLE = 0x33;
    private static final int TRAFFIC = 0x34;

    private static final int TICK_MS = 50;
    private static final int SEND_EVERY_MS = 200;
    private static final int CALL_TIMEOUT_MS = 6_000;
    private static final int LINK_TIMEOUT_MS = 4_000;
    private static final int CLEAR_AFTER_MS = 600;
    private static final int CHARS_PER_SEND = 60;
    /** From accepting an FEC command to being ready for text, as real ones take. */
    private static final int FEC_READY_MS = 60;
    /** How long the PD bug check's text takes: one pass with the bug, three without. Other FEC is much faster here. */
    private static final int PD_CHECK_MS = 3_900;
    private static final int PD_CHECK_PATCHED_MS = 11_900;
    private static final String SIGN_ON = "\r\nSIMULATED PK-232, not a real TNC\r\nRelease 13.SEP.95\r\ncmd:";
    /** The product byte of a PK-900. */
    private static final int PK900 = 0xE3;
    static final int[] PK900_V7_1 = {0x95, 0x09, 0x15, PK900};
    /** Supported v7.1 in {@code CompatChecker}. */
    private static final int[] V7_1 = {0x95, 0x09, 0x13, 0xC2};

    private enum Mode {
        STANDBY("Pt"), LISTEN("PN"), ARQ("PG"), FEC("PD");

        private final String tag;

        Mode(String tag) {
            this.tag = tag;
        }
    }

    private final SimAir air;
    private final boolean listenAfterFec;
    private final int[] fingerprint;
    private final LinkedBlockingQueue<byte[]> toHost = new LinkedBlockingQueue<>();
    private final HostFrameCodec.FrameParser parser = new HostFrameCodec.FrameParser();
    private final StringBuilder commandLine = new StringBuilder();
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "sim-tnc");
        t.setDaemon(true);
        return t;
    });

    private volatile boolean open;
    private byte[] unread = new byte[0];

    private boolean hostMode;
    final SimSettings settings;
    private int address;
    private boolean transmitOk = true;
    private boolean mailbox;

    private Mode mode = Mode.STANDBY;
    private int status = STANDBY;
    private boolean longPath;
    private String calling;
    private long callEnds;
    private String peer;
    private boolean sending;
    private boolean seize;
    /** Called while listening, so back to Listen when the link ends, as v7.0a and v7.2 both do. */
    private boolean listenAfterLink;
    private long lastHeard;
    private long nextSend;
    private long trafficUntil;
    private boolean fecEnding;
    /** Told to send, and hasn't begun. */
    private boolean starting;
    private long channelBusy;
    private long fecReady;
    private volatile int pdCheckMs = PD_CHECK_MS;
    /** The FEC command was the PD bug check's. */
    private boolean pdCheck;
    private final ByteArrayOutputStream tx = new ByteArrayOutputStream();

    /** @param listenAfterFec true to act like newer firmware, which returns to Listen after FEC */
    SimTnc(SimAir air, boolean listenAfterFec) {
        this(air, listenAfterFec, V7_1);
    }

    /** @param fingerprint the four bytes the program identifies the firmware by */
    SimTnc(SimAir air, boolean listenAfterFec, int[] fingerprint) {
        this.fingerprint = fingerprint;
        settings = fingerprint[3] == PK900 ? SimSettings.ofAPk900() : new SimSettings();
        this.air = air;
        this.listenAfterFec = listenAfterFec;
        air.listen(this::heard);
        clock.scheduleAtFixedRate(this::tick, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS);
    }

    /** Firmware 7.0, before December 1993. */
    SimTnc withoutGateway() {
        settings.without("Pr", "Ar");
        return this;
    }

    /** The firmware with an N after its date: the same fingerprint, and no Pactor. */
    SimTnc withoutPactor() {
        settings.without("PB", "PH", "PV", "Mf", "Pr", "Ar");
        return this;
    }

    /** Acts like one whose firmware uses the repeat count. */
    SimTnc patched() {
        return pdCheckTakes(PD_CHECK_PATCHED_MS);
    }

    SimTnc pdCheckTakes(int ms) {
        pdCheckMs = ms;
        return this;
    }

    synchronized boolean mayTransmit() {
        return transmitOk;
    }

    // ---- the serial side

    @Override
    public void open(PortSettings settings) {
        toHost.clear();
        unread = new byte[0];
        open = true;
    }

    @Override
    public void close() {
        open = false;
    }

    @Override
    public boolean isOpen() {
        return open;
    }

    @Override
    public String portName() {
        return "SIM";
    }

    @Override
    public void write(byte[] data) throws IOException {
        if (!open) {
            throw new IOException("Not open");
        }
        tell(true, data, data.length);
        synchronized (this) {
            for (byte b : data) {
                if (hostMode) {
                    HostFrameCodec.Frame frame = parser.feed(b);
                    if (frame != null) {
                        hostFrame(frame);
                    }
                } else {
                    commandByte(b);
                }
            }
        }
    }

    @Override
    public int read(byte[] buf) {
        if (!open) {
            return -1;
        }
        if (unread.length == 0) {
            try {
                byte[] next = toHost.poll(50, TimeUnit.MILLISECONDS);
                if (next == null) {
                    return 0;
                }
                unread = next;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return -1;
            }
        }
        int n = Math.min(buf.length, unread.length);
        System.arraycopy(unread, 0, buf, 0, n);
        unread = java.util.Arrays.copyOfRange(unread, n, unread.length);
        tell(false, buf, n);
        return n;
    }

    private void commandByte(byte b) {
        if (b == '*') {
            commandLine.setLength(0);
            text(SIGN_ON);
        } else if (b == '\r') {
            String line = commandLine.toString();
            commandLine.setLength(0);
            if (line.endsWith("HOST ON")) {
                hostMode = true;
                parser.reset();
            } else {
                text(line.endsWith("RESTART") ? SIGN_ON : "\r\ncmd:");
            }
        } else {
            commandLine.append((char) (b & 0xFF));
        }
    }

    private void hostFrame(HostFrameCodec.Frame frame) {
        if (frame.ctl == HostFrameCodec.CTL_GLOBAL && mode == Mode.FEC && status == STANDBY && now() < fecReady) {
            // The same fault with a command: a character is lost, and the TNC never answers. Real ones lose
            // about 1 in 25 here. This one always does, so that a run shows it.
            return;
        }
        if (frame.ctl == HostFrameCodec.CTL_DATA_CH0) {
            byte[] text = frame.payload;
            if (mode == Mode.FEC && status != IDLE && text.length > 3) {
                // The fault in docs/BugsQuirks.md: characters are lost while it changes mode.
                tx.write(text[0]);
                tx.write(text, 3, text.length - 3);
            } else {
                tx.writeBytes(text);
            }
            push(HostFrameCodec.CTL_DATA_ACK, new byte[] {'X', 'X', 0});
            return;
        }
        String command = new String(frame.payload, StandardCharsets.US_ASCII);
        if (frame.ctl != HostFrameCodec.CTL_GLOBAL || command.length() < 2) {
            return;
        }
        String args = command.substring(2);
        // A space alone means something: it empties MYPTCALL.
        command(command.substring(0, 2), args.isBlank() && !args.isEmpty() ? " " : args.trim());
    }

    private String me() {
        String pactor = settings.get("Mf");
        return pactor == null || pactor.isEmpty() ? settings.get("ML").split("/")[0] : pactor;
    }

    private void command(String name, String args) {
        byte[] answer = settings.answer(name + args);
        if (answer != null) {
            push(HostFrameCodec.CTL_GLOBAL, answer);
            return;
        }
        switch (name) {
            case "GG" -> ok(name);
            case "HO" -> {
                ok(name);
                hostMode = !args.equals("N");
            }
            case "AE" -> {
                address = Integer.parseInt(args);
                ok(name);
            }
            case "MM" -> {
                int i = address++ - 6;
                reply(String.format("MM$%02X", i >= 0 && i < fingerprint.length ? fingerprint[i] : 0));
            }
            case "IO" -> reply("IO$00");
            case "XO" -> {
                if (args.isEmpty()) {
                    reply("XO" + (transmitOk ? "ON" : "OFF"));
                } else {
                    transmitOk = args.startsWith("Y");
                    ok(name);
                }
            }
            case "TL" -> {
                if (args.isEmpty()) {
                    reply("TL" + (mailbox ? "ON" : "OFF"));
                } else {
                    mailbox = args.startsWith("Y");
                    ok(name);
                }
            }
            case "OP" -> reply("OP" + mode.tag + (char) status
                    + (sending || mode == Mode.FEC ? 'S' : 'R') + "10" + (longPath ? '1' : '0') + "0");
            case "Pt", "PN" -> {
                ok(name);
                if (peer == null) {
                    calling = null;
                    enter(name.equals("PN") ? Mode.LISTEN : Mode.STANDBY);
                }
            }
            case "PG" -> {
                ok(name);
                longPath = args.startsWith("!");
                calling = args.replace("!", "").toUpperCase();
                callEnds = now() + CALL_TIMEOUT_MS;
                starting = true;
                mode = Mode.ARQ;
                sending = true;
                status(PHASING);
            }
            case "PD" -> {
                ok(name);
                mode = Mode.FEC;
                fecEnding = false;
                starting = true;
                pdCheck = args.equals("1,3");
                status(STANDBY);
                fecReady = now() + FEC_READY_MS;
            }
            case "TC" -> {
                tx.reset();
                ok(name);
            }
            case "RC" -> {
                ok(name);
                calling = null;
                peer = null;
                tx.reset();
                enter(Mode.STANDBY);
            }
            case "AG" -> {
                ok(name);
                seize = peer != null && !sending;
            }
            // Unknown command.
            default -> push(HostFrameCodec.CTL_GLOBAL, new byte[] {(byte) name.charAt(0), (byte) name.charAt(1), 7});
        }
    }

    private void ok(String name) {
        push(HostFrameCodec.CTL_GLOBAL, new byte[] {(byte) name.charAt(0), (byte) name.charAt(1), 0});
    }

    private void reply(String text) {
        push(HostFrameCodec.CTL_GLOBAL, text.getBytes(StandardCharsets.US_ASCII));
    }

    private void linkMessage(String text) {
        push(0x50, (text + "\r\n").getBytes(StandardCharsets.US_ASCII));
    }

    private void push(int ctl, byte[] payload) {
        toHost.add(HostFrameCodec.encodeBlock(ctl, payload));
    }

    private void text(String text) {
        toHost.add(text.getBytes(StandardCharsets.US_ASCII));
    }

    // ---- the air side

    /** {@code UBIT 17}, from the manual. Whether the time of a call already runs then isn't known. */
    private boolean waitsForAClearChannel(long now) {
        starting &= "Y".equals(settings.get("UB17")) && now - channelBusy < CLEAR_AFTER_MS && (calling != null || mode == Mode.FEC);
        if (starting && calling != null) {
            callEnds = now + CALL_TIMEOUT_MS;
        }
        return starting;
    }

    private synchronized void tick() {
        long now = now();
        if (waitsForAClearChannel(now)) {
            return;
        }
        if (calling != null && now >= callEnds) {
            calling = null;
            enter(Mode.STANDBY);
            linkMessage("Timeout");
        }
        if (peer != null && now - lastHeard > LINK_TIMEOUT_MS) {
            linkMessage("Timeout");
            unlink();
        }
        if (peer != null && !sending && status != IDLE && now >= trafficUntil) {
            status(IDLE);
        }
        if (mode == Mode.FEC && status == STANDBY && now >= fecReady) {
            status(IDLE);
        }
        if (now < nextSend) {
            return;
        }
        nextSend = now + SEND_EVERY_MS;
        if (calling != null) {
            say("CALL", calling, longPath ? "1" : "0");
        } else if (peer != null) {
            linkTurn();
        } else if (mode == Mode.FEC) {
            fecTurn();
        }
    }

    private void linkTurn() {
        if (seize) {
            seize = false;
            sending = true;
            status(CHANGEOVER);
            say("SEIZE", peer, "");
            return;
        }
        byte[] waiting = tx.toByteArray();
        if (!sending || waiting.length == 0) {
            say("HERE", peer, "");
            if (sending) {
                status(IDLE);
            }
            return;
        }
        int n = 0;
        while (n < waiting.length && n < CHARS_PER_SEND && waiting[n] != 0x04 && waiting[n] != 0x1A) {
            n++;
        }
        if (n > 0) {
            status(TRAFFIC);
            say("DATA", peer, HexFormat.of().formatHex(waiting, 0, n));
            keep(waiting, n);
        } else if (waiting[0] == 0x1A) {
            keep(waiting, 1);
            sending = false;
            status(CHANGEOVER);
            trafficUntil = now() + SEND_EVERY_MS;
            say("OVER", peer, "");
        } else {
            say("DISC", peer, "");
            unlink();
        }
    }

    private void fecTurn() {
        if (fecEnding) {
            fecEnding = false;
            enter(listenAfterFec ? Mode.LISTEN : Mode.STANDBY);
            return;
        }
        byte[] waiting = tx.toByteArray();
        int n = 0;
        while (n < waiting.length && n < CHARS_PER_SEND && waiting[n] != 0x04) {
            n++;
        }
        if (n > 0) {
            status(TRAFFIC);
            say("FEC", "*", HexFormat.of().formatHex(waiting, 0, n));
            keep(waiting, n);
            if (pdCheck) {
                nextSend = now() + pdCheckMs;
            }
        } else if (waiting.length > 0) {
            keep(waiting, 1);
            fecEnding = true;
            status(IDLE);
        }
    }

    private void keep(byte[] waiting, int from) {
        tx.reset();
        tx.write(waiting, from, waiting.length - from);
    }

    /** Nothing goes out while XMITOK is off. */
    private void say(String what, String to, String body) {
        if (transmitOk) {
            air.send(what + "\t" + me() + "\t" + to + "\t" + body);
        }
    }

    private synchronized void heard(String message) {
        channelBusy = now();
        String[] part = message.split("\t", -1);
        String from = part[1];
        String to = part[2];
        String body = part[3];
        if (part[0].equals("CALL") && mode == Mode.LISTEN && !to.equals(me())) {
            push(0x3F, (">" + to + " <C>\r").getBytes(StandardCharsets.US_ASCII));
        }
        if (part[0].equals("FEC") && mode == Mode.LISTEN) {
            push(0x3F, HexFormat.of().parseHex(body));
        }
        if (!to.equals(me())) {
            return;
        }
        if (part[0].equals("CALL")) {
            if (peer == null && calling == null && mode != Mode.FEC && transmitOk) {
                longPath = body.equals("1");
                listenAfterLink = mode == Mode.LISTEN;
                link(from, false);
            }
            if (from.equals(peer)) {
                say("ANSWER", from, "");
            }
            return;
        }
        if (part[0].equals("ANSWER") && from.equals(calling)) {
            calling = null;
            listenAfterLink = false;
            link(from, true);
            return;
        }
        if (!from.equals(peer)) {
            return;
        }
        lastHeard = now();
        switch (part[0]) {
            case "DATA" -> {
                status(TRAFFIC);
                trafficUntil = now() + 2 * SEND_EVERY_MS;
                push(0x30, HexFormat.of().parseHex(body));
            }
            case "OVER" -> {
                sending = true;
                status(CHANGEOVER);
            }
            case "SEIZE" -> {
                sending = false;
                status(CHANGEOVER);
                trafficUntil = now() + SEND_EVERY_MS;
            }
            case "DISC" -> unlink();
            default -> {
            }
        }
    }

    private void link(String with, boolean caller) {
        peer = with;
        sending = caller;
        seize = false;
        // Not emptied: a real one sends what the last link left behind (both PK-232s, 2026-12-28).
        lastHeard = now();
        mode = Mode.ARQ;
        linkMessage("CONNECTED to " + with + (longPath ? " via LONGPATH" : ""));
        status(IDLE);
    }

    private void unlink() {
        linkMessage("DISCONNECTED: " + peer);
        peer = null;
        if (tx.size() > 0) {
            linkMessage("Transmit data remaining");
        }
        enter(listenAfterLink ? Mode.LISTEN : Mode.STANDBY);
    }

    private void enter(Mode next) {
        mode = next;
        sending = false;
        status(next == Mode.LISTEN ? PHASING : STANDBY);
    }

    private void status(int next) {
        if (status == next) {
            return;
        }
        status = next;
        if ("Y".equals(settings.get("UB10")) && hostMode) {
            push(0x50, new byte[] {(byte) next});
        }
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }
}

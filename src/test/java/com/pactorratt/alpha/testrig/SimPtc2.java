package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.serial.PortSettings;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A simulated PTC-II, to try its driver without a modem. It proves nothing about a real one.
 *
 * <p>Known from the real one, and copied: its answers at the prompt (byte for byte, from the recording), its
 * replies in Hostmode, the status during FEC, that {@code #} commands never fail, that both numbers of
 * {@code #U 1*2} in one command are ignored, the message about the last station after FEC, that a call that
 * isn't answered yet shows as standby with the sending bit, what is said when a link starts and ends, that the
 * end is said a moment before it stops sending, and that a call heard by others is never mentioned in Hostmode.
 *
 * <p>Only from the manual: what {@code CMSG}, {@code HCR}, {@code PDUPLEX}, {@code BOX} and {@code REMOTE} do when they are
 * on, how a linked station's commands are answered, and what is left after a restart.
 *
 * <p>It has its own framing and CRC, so a mistake in the driver's can't cancel out here. It uses the same
 * messages on the air as {@link SimTnc}, so the two can be linked too.
 */
final class SimPtc2 extends TestLink {

    /** What can go wrong with one packet. */
    enum Fault {
        /** The modem never gets the packet. */
        LOST,
        /** It does, but its answer is lost. */
        ANSWER_LOST,
        ANSWER_DAMAGED,
        /** The packet arrives damaged, so the modem wants it again. */
        ASKED_AGAIN
    }

    private static final int TICK_MS = 50;
    private static final int SEND_EVERY_MS = 200;
    private static final int CALL_TIMEOUT_MS = 6_000;
    /** The real one says that a call is over 2.2 s before it stops. */
    private static final int CALL_ENDING_MS = 2_200;
    /** A call that began during the Morse ID, on a real PTC-II. */
    private static final int CUT_SHORT_MS = 500;
    /** The same after a link. */
    private static final int LINK_ENDING_MS = 1_200;
    private static final int LINK_TIMEOUT_MS = 4_000;
    private static final int CHARS_PER_SEND = 60;
    private static final int PACTOR = 31;

    private static final String RECORDING = "/ptc2-first-contact/settings-from-terminal.log";
    private static final String PROMPT = "\u0004 \rcmd: \u0001";
    /** Of a real PTC-IIe in terminal mode 0. */
    private static final String SIMPLE_PROMPT = "\rcmd: ";
    private static final String SIGN_ON = "\rPTC-II System  SIMULATED, not a real modem\r";

    // The status byte.
    private static final int STANDBY = 0;
    private static final int ARQ = 2;
    private static final int FEC = 4;
    private static final int LISTEN = 6;
    private static final int TRAFFIC = 2;
    private static final int IDLE = 3;
    private static final int OVER = 4;
    private static final int NOTHING = 7;

    static final String CONNECT_TEXT = "THE MODEM'S OWN CONNECT TEXT\r";

    /** Markers in the transmit buffer. */
    private static final String CHANGEOVER = "%Q";
    private static final String DISCONNECT = "D";

    private final SimAir air;
    private final LinkedBlockingQueue<byte[]> toHost = new LinkedBlockingQueue<>();
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "sim-ptc2");
        t.setDaemon(true);
        return t;
    });

    // ---- what a test can look at

    /** Every line typed at the prompt. */
    final List<String> typed = new CopyOnWriteArrayList<>();
    /** Every command in Hostmode, except polls, and {@code text N} for text. In the order they were carried out. */
    final List<String> commands = new CopyOnWriteArrayList<>();
    /** Anything a driver must never do. */
    final List<String> wrong = new CopyOnWriteArrayList<>();
    private final Deque<Fault> faults = new ArrayDeque<>();
    /** Settings it won't take a value for at its prompt. */
    final Set<String> refused = new HashSet<>();
    /** {@code #DD} does nothing. */
    volatile boolean deafToStop;
    /** It calls, but says that it doesn't. */
    volatile boolean deniesCalls;
    volatile boolean takesNoText;
    /** What is in its transmit buffer stays there for now. A real one can take seconds for it. */
    volatile boolean sendsNothing;
    /** How often the other station's modem hands the link back within the same exchange, which its status never shows. */
    volatile int comesStraightBack;
    /**
     * How long a new turn takes to show. Real ones say that they are receiving for up to a second more, while their buffer is
     * already empty and the text is still on its way.
     */
    volatile int showsTurnLateMs;
    /**
     * What it hears of others while it is at its prompt with {@code LISTEN} on, such as {@code "[CONNECT FRAME:  N0ZZZ]"}. A real
     * one shows it at any moment (2026-12-29). Here it comes in one piece with a prompt, and then right after one.
     */
    volatile String hears;
    /** The next answers to these end in something else than the prompt, even with {@code LISTEN} off. */
    final Set<String> covered = ConcurrentHashMap.newKeySet();
    /** No answer to this command arrives, however often it is sent again. */
    volatile String silentAbout;
    volatile int callTimeoutMs = CALL_TIMEOUT_MS;
    /** {@code STATUS} 2 makes no difference in Hostmode. */
    volatile boolean keepsItsStatusToItself;
    /** How often it was asked for its status in Hostmode. */
    final AtomicInteger statusAsked = new AtomicInteger();

    // ---- the modem

    private volatile boolean open;
    private byte[] unread = new byte[0];
    private boolean on = true;
    private boolean fresh;
    private boolean elsewhere;
    private boolean inPacket;
    private boolean hostmode;
    private boolean licensed;
    private String prompt = PROMPT;
    private boolean reportsStatus;
    private int answerMs;
    private final Map<String, String> answers = new HashMap<>();
    private final Map<String, String> settings = new HashMap<>();
    /** {@code CTEXT} as it is at first. */
    private String recordedText;
    private final StringBuilder line = new StringBuilder();

    private final ByteArrayOutputStream packet = new ByteArrayOutputStream();
    private int headers;
    private boolean escaped;
    private int lastCounter = -1;
    private boolean silent;
    private byte[] lastReply = {};
    /** What it last said its status was: the status byte and the speed level. */
    private int saidStatus = -1;
    private final Deque<byte[]> news = new ArrayDeque<>();

    private int mode = STANDBY;
    private int activity = NOTHING;
    private boolean sending;
    private int level;
    private int fecMode;
    private int fecCount = 2;
    private long fecTraffic;
    private String calling;
    private boolean longPath;
    private long callEnds;
    private boolean callEnding;
    /** {@code %L} came during a call or the Morse ID. A real one then says that it only listens. */
    private boolean disguised;
    private String peer;
    private String lastPeer = "N0ZZZ";
    private boolean seize;
    private long receivingSince;
    private long turnShows;
    private long linkEnds;
    private long lastHeard;
    private long nextSend;
    private final List<Object> tx = new ArrayList<>();
    /** The first of them has been sent in part. */
    private boolean started;
    /** Characters the other station has confirmed in this link. The callsign of a station that called counts too. */
    private long confirmed;

    SimPtc2(SimAir air) {
        this.air = air;
        readRecording();
        air.listen(this::heard);
        clock.scheduleAtFixedRate(this::tick, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS);
    }

    // ---- set up by a test

    synchronized SimPtc2 licensed() {
        licensed = true;
        settings.put("MYLEVEL", "3");
        return this;
    }

    /** @param letter as the first property of {@code VERSION #} has it */
    synchronized SimPtc2 model(String letter) {
        answers.put("VERSION #", answers.get("VERSION #").replaceFirst("#0:\\w", "#0:" + letter));
        return this;
    }

    /**
     * For another model: something it has and the recorded one doesn't, or shows in another way.
     *
     * @param answer without the prompt, such as {@code "\r*** THIS SETTING: 1\r"}. Its number is the setting's value.
     */
    synchronized SimPtc2 shows(String command, String answer) {
        answers.put(command, answer + prompt);
        Matcher value = VALUE_AT.getOrDefault(command, NUMBER_AT).matcher(answer);
        if (value.find()) {
            settings.put(command, value.group(1));
        }
        return this;
    }

    /** For another model: a command it doesn't have. A real one answers any mistake this way. */
    synchronized SimPtc2 lacks(String command) {
        settings.remove(command);
        answers.put(command, "\r*** ERROR: PSE TYPE HELP\r" + prompt);
        return this;
    }

    /** As the terminal mode it has when new, where nothing follows the prompt. */
    synchronized SimPtc2 simpleTerminal() {
        answers.replaceAll((command, answer) -> answer.replace(PROMPT, SIMPLE_PROMPT));
        prompt = SIMPLE_PROMPT;
        return this;
    }

    /** Takes as long as a real one to answer at its prompt. */
    synchronized SimPtc2 atRealSpeed() {
        answerMs = 20;
        return this;
    }

    /** Reports its status by itself, as with {@code STATUS 2}: behind an answer, and in the middle of one. */
    synchronized SimPtc2 reportsStatus() {
        reportsStatus = true;
        return this;
    }

    /** As if another program had left it there. */
    synchronized SimPtc2 inHostmode() {
        hostmode = true;
        return this;
    }

    /** Just switched on, so it doesn't know yet how fast the other end talks. */
    synchronized SimPtc2 fresh() {
        fresh = true;
        return this;
    }

    synchronized void switchOff() {
        on = false;
    }

    /** As after {@code RESET}, or without power for a moment: at its prompt, and not knowing how fast the other end talks. */
    synchronized void restart() {
        stop();
        linkEnds = 0;
        hostmode = false;
        fresh = true;
        line.setLength(0);
        news.clear();
    }

    /** In its Packet menu, which only {@code QUIT} leaves. */
    synchronized SimPtc2 inPacket() {
        inPacket = true;
        return this;
    }

    /** In another menu, where a command would mean something else. */
    synchronized SimPtc2 elsewhere() {
        elsewhere = true;
        return this;
    }

    synchronized void set(String setting, String value) {
        settings.put(setting, value);
    }

    synchronized String get(String setting) {
        return settings.get(setting);
    }

    synchronized Map<String, String> settings() {
        return new HashMap<>(settings);
    }

    synchronized boolean isInHostmode() {
        return hostmode;
    }

    /** After a call or link has ended, and before it is quiet. */
    synchronized boolean sendsItsId() {
        return calling != null && callEnding || now() < linkEnds;
    }

    synchronized boolean onTheAir() {
        return mode == ARQ || mode == FEC || now() < linkEnds;
    }

    /** It gives up by itself what it is doing. */
    synchronized void giveUp() {
        stop();
    }

    synchronized void startFec() {
        fecMode = 1;
        begin(FEC);
    }

    synchronized void faults(Fault... next) {
        faults.addAll(List.of(next));
    }

    /** What the modem says at its prompt, from the recording of the real one. */
    private void readRecording() {
        try (InputStream in = SimPtc2.class.getResourceAsStream(RECORDING)) {
            Map<String, StringBuilder> recorded = new HashMap<>();
            StringBuilder answer = null;
            for (String event : new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
                String[] part = event.split(" ", 3);
                if (part.length < 3 || !part[2].matches("[0-9A-F]{2}( [0-9A-F]{2})*")) {
                    continue;
                }
                String bytes = new String(HexFormat.ofDelimiter(" ").parseHex(part[2]), StandardCharsets.ISO_8859_1);
                if (part[1].equals("TX")) {
                    if (bytes.startsWith("JHOST")) {
                        break;
                    }
                    answer = new StringBuilder();
                    recorded.put(bytes.strip(), answer);
                } else if (answer != null) {
                    answer.append(bytes);
                }
            }
            recorded.forEach((command, shown) -> answers.put(command, shown.toString()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        // Not recorded, because it could be personal. This is the form a real one gives it.
        answers.put("CTEXT", "\rConnect-Text:\r-------------\rHello from the test\r\rcall later\r" + PROMPT);
        answers.forEach((command, answer) -> {
            Matcher value = VALUE_AT.getOrDefault(command, NUMBER_AT).matcher(answer);
            if (!command.isEmpty() && !command.equals("VERSION #") && !command.equals("NAVTEX") && value.find()) {
                settings.put(command, value.group(1));
            }
        });
        recordedText = settings.get("CTEXT");
    }

    /** Where an answer has the value: after the last colon of its first line, or somewhere of its own. */
    private static final Pattern NUMBER_AT = Pattern.compile("^\\r?[^\\r]*: *(-?\\d+)");
    private static final Map<String, Pattern> VALUE_AT = Map.of(
            "MYCALL", Pattern.compile(">(.*)<"),
            "MYSELC", Pattern.compile("\\((\\w+)="),
            "PHASE", Pattern.compile("^\\r?[^:]*: (-?\\d+)"),
            "CWID", Pattern.compile(": (\\d+  \\d+)"),
            "SERBAUD", Pattern.compile(": +(\\d+ BD \\(auto\\)|\\d+ BD)"),
            "CTEXT", Pattern.compile("(?s)-\\r(.*?)\\r(?:\\u0004 )?\\rcmd: "));

    /** As a real one takes it, and then shows it. @return the answer */
    private String setAtPrompt(String name, String value) {
        if (refused.contains(name)) {
            return "\r*** ERROR: PSE TYPE HELP\r" + prompt;
        }
        settings.put(name, switch (name) {
            case "CTEXT" -> value.replace('#', '\r');
            case "CWID" -> value.replaceAll(" +", "  ");
            case "SERBAUD" -> value.equals("AUTO") ? "9600 BD (auto)" : value + " BD";
            default -> value;
        });
        return answer(name);
    }

    // ---- the serial side

    @Override
    public void open(PortSettings where) {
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
            for (int i = 0; i < data.length && on; i++) {
                if (hostmode) {
                    packetByte(data[i] & 0xFF);
                } else {
                    typedByte((char) (data[i] & 0xFF));
                }
            }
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
        // In pieces, as a real port gives them.
        int n = Math.min(Math.min(buf.length, 5), unread.length);
        System.arraycopy(unread, 0, buf, 0, n);
        unread = Arrays.copyOfRange(unread, n, unread.length);
        tell(false, buf, n);
        return n;
    }

    private void show(String text) {
        toHost.add(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    /** At the prompt. With this setting at 1, as in a new modem, a line feed comes after each line. */
    private String lines(String text) {
        return "1".equals(settings.get("LFIGNORE")) ? text.replace("\u0004 \r", "\u0004\r").replace("\r", "\r\n") : text;
    }

    // ---- at the prompt

    private void typedByte(char c) {
        if (c == 0x1E && !fresh) {
            show("\u001E" + (char) status());
            return;
        }
        if (onTheAir()) {
            wrong.add("typed into a call or a link");
            return;
        }
        if (c != '\r') {
            line.append(c);
            return;
        }
        String command = line.toString();
        line.setLength(0);
        typed.add(command);
        if (elsewhere) {
            if (!command.isEmpty()) {
                wrong.add("typed in another menu: " + command);
            }
            show("\u0004 \rfax: \u0001");
            return;
        }
        if (inPacket) {
            // As the real PTC-IIe did on 2026-12-30.
            inPacket = !command.equals("QUIT");
            if (inPacket && !command.isEmpty()) {
                wrong.add("typed in the Packet menu: " + command);
            }
            show(lines(inPacket ? prompt.replace("cmd:", "pac:") : prompt));
            return;
        }
        if (fresh) {
            fresh = false;
            show(SIGN_ON);
            clock.schedule(() -> show(prompt), 900, TimeUnit.MILLISECONDS);
            return;
        }
        if (command.isEmpty()) {
            show(lines(prompt));
        } else if (command.equals("JHOST4")) {
            hostmode = true;
            headers = 0;
            lastCounter = -1;
        } else if (answers.containsKey(command) || command.matches("[A-Z]+ .+") && settings.containsKey(command.split(" ")[0])) {
            String[] part = command.split(" ", 2);
            String answer = isLocked(part[0]) ? "\r*** COMMAND LOCKED!\r" + prompt
                    : answers.containsKey(command) ? answer(command) : setAtPrompt(part[0], part[1]);
            String news = "\u001E" + (char) status();
            answer = lines(answer);
            String shown = !reportsStatus ? answer : typed.size() % 2 == 0 ? answer + news
                    : answer.substring(0, answer.length() / 2) + news + answer.substring(answer.length() / 2);
            boolean hearsNow = hears != null && !"0".equals(settings.get("LISTEN"));
            String heardNow = hearsNow ? lines("\r" + hears + "\r") : "";
            if (answerMs > 0) {
                clock.schedule(() -> show(shown + heardNow), answerMs, TimeUnit.MILLISECONDS);
            } else if (covered.remove(command)) {
                show(shown + lines("\r*** STBY >>>\r"));
            } else if (typed.size() % 3 == 0) {
                show(shown + heardNow);
            } else {
                show(shown);
                if (typed.size() % 3 == 1 && hearsNow) {
                    show(heardNow);
                }
            }
        } else {
            wrong.add("typed at the prompt: " + command);
            show("\r*** ?" + prompt);
        }
    }

    /** Then it isn't even shown. */
    private boolean isLocked(String name) {
        return "1".equals(settings.get("LOCK")) && !name.equals("LOCK") && !name.equals("LISTEN") && !name.equals("VERSION");
    }

    private String answer(String command) {
        String answer = answers.get(command);
        String now = settings.get(command);
        return command.equals("VERSION #") ? answer.replace("#5:N", licensed ? "#5:V" : "#5:N")
                : now == null ? answer : withValue(command, answer, now);
    }

    private static String withValue(String command, String answer, String value) {
        // Only this one has a plus.
        String now = command.equals("PHASE") && value.matches("[1-9]\\d*") ? "+" + value : value;
        Matcher at = VALUE_AT.getOrDefault(command, NUMBER_AT).matcher(answer);
        return at.find() ? answer.substring(0, at.start(1)) + now + answer.substring(at.end(1)) : answer;
    }

    // ---- Hostmode: the packets

    private void packetByte(int b) {
        if (headers < 2) {
            headers = b == 0xAA ? headers + 1 : 0;
            packet.reset();
            escaped = false;
            return;
        }
        if (escaped) {
            escaped = false;
            if (b != 0) {
                headers = 0;
                return;
            }
        } else if (b == 0xAA) {
            escaped = true;
            packet.write(b);
            if (isWhole()) {
                // The zero after it still comes, and is no header.
                take();
            }
            return;
        } else {
            packet.write(b);
        }
        if (isWhole()) {
            take();
        }
    }

    /** Channel, code, length less one, the data, two bytes of CRC. */
    private boolean isWhole() {
        byte[] got = packet.toByteArray();
        return got.length > 2 && got.length == (got[2] & 0xFF) + 6;
    }

    private void take() {
        headers = 0;
        byte[] got = packet.toByteArray();
        Fault fault = faults.poll();
        if (fault == Fault.LOST) {
            return;
        }
        int end = got.length - 2;
        if (fault == Fault.ASKED_AGAIN || crc(got, end) != ((got[end] & 0xFF) | (got[end + 1] & 0xFF) << 8)) {
            toHost.add(new byte[] {(byte) 0xAA, (byte) 0xAA, (byte) 0xAA, 0x55});
            return;
        }
        int counter = got[1] & 0x80;
        if (counter != lastCounter || (got[1] & 0x40) != 0) {
            lastCounter = counter;
            byte[] data = Arrays.copyOfRange(got, 3, end);
            int channel = got[0] & 0xFF;
            silent = new String(data, StandardCharsets.US_ASCII).equals(silentAbout);
            lastReply = (got[1] & 1) == 0 ? text(channel, data)
                    : command(channel, new String(data, StandardCharsets.US_ASCII));
        }
        if (fault == Fault.ANSWER_LOST || silent) {
            return;
        }
        byte[] reply = lastReply.clone();
        if (fault == Fault.ANSWER_DAMAGED) {
            reply[reply.length - 1] ^= 0x01;
        }
        toHost.add(reply);
    }

    /** The CRC with a table, as the manual does it. */
    private static final int[] CRC = new int[256];

    static {
        for (int i = 0; i < 256; i++) {
            int accu = 0;
            int data = i;
            for (int bit = 0; bit < 8; bit++) {
                accu = ((data ^ accu) & 1) != 0 ? accu >> 1 ^ 0x8408 : accu >> 1;
                data >>= 1;
            }
            CRC[i] = accu;
        }
    }

    private static int crc(byte[] data, int length) {
        int crc = 0xFFFF;
        for (int i = 0; i < length; i++) {
            crc = crc >> 8 & 0xFF ^ CRC[(crc ^ data[i]) & 0xFF];
        }
        return ~crc & 0xFFFF;
    }

    private static byte[] reply(int channel, int code, byte[] data) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(channel);
        body.write(code);
        if (code >= 6) {
            body.write(data.length - 1);
        }
        body.writeBytes(data);
        if (code >= 1 && code <= 5) {
            body.write(0);
        }
        int crc = crc(body.toByteArray(), body.size());
        body.write(crc);
        body.write(crc >> 8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xAA);
        out.write(0xAA);
        for (byte b : body.toByteArray()) {
            out.write(b);
            if (b == (byte) 0xAA) {
                out.write(0);
            }
        }
        return out.toByteArray();
    }

    private static byte[] ok(int channel) {
        return reply(channel, 0, new byte[0]);
    }

    private static byte[] says(int channel, int code, String text) {
        return reply(channel, code, text.getBytes(StandardCharsets.ISO_8859_1));
    }

    // ---- Hostmode: what they do

    private int status() {
        if (disguised && (calling != null || now() < linkEnds)) {
            return 0x80 | (settings.get("LISTEN").equals("0") ? STANDBY : LISTEN) << 4 | NOTHING;
        }
        return now() < linkEnds ? 0x80 | ARQ << 4 | 8 | TRAFFIC : calling != null ? 0x8F : 0x80 | mode << 4 | (sending && !turnHidden() ? 8 : 0) | activity;
    }

    private boolean turnHidden() {
        return sending && now() < turnShows;
    }

    private int speed() {
        return level == 0 ? 1 : 0;
    }

    private byte[] text(int channel, byte[] data) {
        commands.add("text " + data.length);
        if (channel != PACTOR) {
            wrong.add("text to channel " + channel + ", which would go out as Packet");
        } else if (takesNoText) {
            return says(channel, 2, "TNC BUSY - LINE IGNORED");
        } else if (peer != null || mode == FEC) {
            queue(new String(data, StandardCharsets.ISO_8859_1));
        }
        return ok(channel);
    }

    /** With {@code HCR} at 1, an empty line hands the link over (manual, 6.44). */
    private void queue(String text) {
        int empty = peer != null && "1".equals(settings.get("HCR")) ? text.indexOf("\r\r") : -1;
        if (empty < 0) {
            tx.add(text);
            return;
        }
        tx.add(text.substring(0, empty + 2));
        tx.add(CHANGEOVER);
        if (empty + 2 < text.length()) {
            queue(text.substring(empty + 2));
        }
    }

    private byte[] command(int channel, String command) {
        if (channel == 255) {
            // As a real PTC-II and PTC-IIe do with STATUS 2: a change is on the list until the status is read.
            boolean changed = "2".equals(settings.get("STATUS")) && !keepsItsStatusToItself
                    && saidStatus >= 0 && saidStatus != (status() << 8 | speed());
            ByteArrayOutputStream list = new ByteArrayOutputStream();
            if (!news.isEmpty()) {
                list.write(PACTOR + 1);
            }
            if (changed) {
                list.write(254 + 1);
            }
            return reply(255, 1, list.toByteArray());
        }
        if (channel == 254) {
            statusAsked.incrementAndGet();
            saidStatus = status() << 8 | speed();
            return reply(254, 7, new byte[] {(byte) status(), (byte) level, (byte) speed(), (byte) 0x80});
        }
        if (command.equals("G")) {
            return channel == PACTOR && !news.isEmpty() ? news.poll() : ok(channel);
        }
        if (command.equals("%T")) {
            return channel == PACTOR ? says(channel, 1, String.valueOf(confirmed)) : ok(channel);
        }
        if (command.equals("L")) {
            // As the real ones do: what is on its way doesn't count, but a changeover that waits does.
            return says(channel, 1, "0 0 " + (channel == PACTOR && !turnHidden() ? tx.size() - (started ? 1 : 0) : 0) + " 0 0 " + (peer == null ? 0 : 4));
        }
        commands.add(command);
        if (channel != PACTOR) {
            wrong.add(command + " on channel " + channel);
            return ok(channel);
        }
        if (command.startsWith("#")) {
            menuCommand(command.substring(1).toUpperCase(Locale.ROOT));
            return ok(channel);
        }
        String[] part = command.split(" ", 2);
        switch (part[0]) {
            case "I" -> {
                if (part.length == 1) {
                    return says(channel, 1, settings.get("MYCALL"));
                }
                settings.put("MYCALL", part[1]);
            }
            case "%V" -> {
                return says(channel, 1, "4.0   2.08 T");
            }
            case "%L" -> {
                if (part.length == 1) {
                    return says(channel, 1, settings.get("LISTEN"));
                }
                settings.put("LISTEN", part[1]);
                disguised = calling != null || now() < linkEnds;
                rest();
            }
            case "C" -> {
                boolean cutShort = disguised && sendsItsId();
                if (calling != null && !cutShort) {
                    // As the real one does. The first call goes on.
                    return says(channel, 1, calling);
                }
                longPath = part[1].startsWith("!");
                calling = part[1].replace("!", "").toUpperCase(Locale.ROOT);
                callEnds = now() + (cutShort ? CUT_SHORT_MS : callTimeoutMs);
                callEnding = false;
                lastPeer = calling;
                begin(ARQ);
                if (deniesCalls) {
                    return says(channel, 2, "INVALID COMMAND");
                }
            }
            case "D" -> {
                if (peer == null) {
                    // With the code for an ordinary answer, as the real one does during FEC.
                    return says(channel, 1, "CHANNEL NOT CONNECTED");
                }
                if (tx.contains(DISCONNECT)) {
                    dirtyDisconnect();
                } else {
                    tx.add(DISCONNECT);
                }
            }
            case "%Q" -> {
                if (sending) {
                    tx.add(CHANGEOVER);
                }
            }
            case "%I" -> seize = peer != null && !sending;
            case "%C" -> clearBuffer();
            case "JHOST0" -> {
                hostmode = false;
                line.setLength(0);
                if (onTheAir()) {
                    wrong.add("left Hostmode while on the air");
                }
                news.clear();
            }
            default -> {
                return says(channel, 2, "INVALID COMMAND");
            }
        }
        return ok(channel);
    }

    /** A mistake is never reported. */
    private void menuCommand(String command) {
        String[] part = command.split(" ", 2);
        String value = part.length > 1 ? part[1] : "";
        if (part[0].equals("DD")) {
            if (!deafToStop) {
                dirtyDisconnect();
            }
        } else if (part[0].equals("D")) {
            if (mode == FEC || peer != null) {
                tx.add(DISCONNECT);
            }
        } else if (part[0].equals("U")) {
            if (value.matches("\\*[1-5]")) {
                fecCount = value.charAt(1) - '0';
            } else if (value.matches("\\d+")) {
                fecMode = Integer.parseInt(value);
                if (fecMode <= 10 || licensed && fecMode >= 30 && fecMode <= 41) {
                    begin(FEC);
                }
            }
        } else if (settings.containsKey(part[0]) && value.matches("-?\\d+")) {
            if (!isLocked(part[0])) {
                settings.put(part[0], value);
            }
        }
    }

    private void linkNews(String text) {
        news.add(says(PACTOR, 3, "(" + PACTOR + ") " + text));
    }

    // ---- on the air

    private void begin(int next) {
        disguised = false;
        mode = next;
        activity = IDLE;
        sending = true;
        nextSend = now() + SEND_EVERY_MS;
        confirmed = 0;
        clearBuffer();
    }

    private void clearBuffer() {
        tx.clear();
        started = false;
    }

    /** Back to doing nothing, or listening. */
    private void rest() {
        if (mode != ARQ && mode != FEC) {
            mode = settings.get("LISTEN").equals("0") ? STANDBY : LISTEN;
            activity = NOTHING;
        }
    }

    private void stop() {
        mode = STANDBY;
        sending = false;
        level = 0;
        peer = null;
        calling = null;
        seize = false;
        clearBuffer();
        rest();
    }

    private void dirtyDisconnect() {
        linkEnds = 0;
        if (onTheAir()) {
            if (calling == null) {
                linkNews("DISCONNECTED fm " + lastPeer);
            }
            stop();
        }
    }

    private synchronized void tick() {
        long now = now();
        // 255 switches the limit off (manual, 6.57), so then it never stops by itself.
        if (calling != null && now >= callEnds && !"255".equals(settings.get("MAXERR"))) {
            if (!callEnding) {
                callEnding = true;
                callEnds = now + CALL_ENDING_MS;
                linkNews("DISCONNECTED fm " + calling);
            } else {
                stop();
            }
        }
        if (peer != null && now - lastHeard > LINK_TIMEOUT_MS) {
            linkNews("DISCONNECTED fm " + peer);
            stop();
        }
        if (now < nextSend) {
            return;
        }
        nextSend = now + SEND_EVERY_MS;
        if (calling != null) {
            say("CALL", calling, longPath ? "1" : "0");
        } else if (peer != null) {
            linkTurn();
        } else if (mode == FEC) {
            fecTurn();
        }
    }

    private void linkTurn() {
        // Pactor duplex: it hands over when it has nothing to send, and takes the link after a while when it has (manual, 5.12).
        boolean duplex = "1".equals(settings.get("PDUPLEX"));
        if (duplex && sending && tx.isEmpty()) {
            tx.add(CHANGEOVER);
        }
        seize |= duplex && !sending && !tx.isEmpty()
                && now() - receivingSince >= Integer.parseInt(settings.get("PDTIMER")) * 1_000L;
        if (seize) {
            seize = false;
            sending = true;
            activity = OVER;
            say("SEIZE", peer, "");
            return;
        }
        if (!sending || tx.isEmpty() || sendsNothing || turnHidden()) {
            say("HERE", peer, "");
            activity = sending ? IDLE : activity == OVER ? IDLE : activity;
            return;
        }
        Object next = tx.getFirst();
        if (next.equals(CHANGEOVER)) {
            tx.removeFirst();
            say("OVER", peer, "");
            if (comesStraightBack > 0) {
                comesStraightBack--;
                activity = IDLE;
                return;
            }
            sending = false;
            receivingSince = now();
            activity = OVER;
        } else if (next.equals(DISCONNECT)) {
            say("DISC", peer, "");
            linkNews("DISCONNECTED fm " + peer);
            stop();
            linkEnds = now() + LINK_ENDING_MS;
        } else {
            activity = TRAFFIC;
            String piece = piece((String) next);
            confirmed += piece.length();
            say("DATA", peer, hex(piece));
        }
    }

    private void fecTurn() {
        if (now() < fecTraffic) {
            return;
        }
        Object next = tx.isEmpty() ? null : tx.getFirst();
        if (next == null) {
            activity = IDLE;
        } else if (next.equals(DISCONNECT)) {
            // It names the last station, though there was no link.
            linkNews("DISCONNECTED fm " + lastPeer);
            stop();
        } else {
            activity = TRAFFIC;
            fecTraffic = now() + (long) SEND_EVERY_MS * fecCount;
            say("FEC", "*", hex(piece((String) next)));
        }
    }

    private String piece(String text) {
        int n = Math.min(CHARS_PER_SEND, text.length());
        if (n == text.length()) {
            tx.removeFirst();
        } else {
            tx.set(0, text.substring(n));
        }
        started = n < text.length();
        return text.substring(0, n);
    }

    private static String hex(String text) {
        return HexFormat.of().formatHex(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    private void say(String what, String to, String body) {
        air.send(what + "\t" + settings.get("MYCALL") + "\t" + to + "\t" + body + "\t" + settings.get("MYLEVEL"));
    }

    private void received(String body) {
        news.add(reply(PACTOR, 7, HexFormat.of().parseHex(body)));
    }

    private synchronized void heard(String message) {
        String[] part = message.split("\t", -1);
        String what = part[0];
        String from = part[1];
        String to = part[2];
        String body = part[3];
        int theirLevel = part.length > 4 ? Integer.parseInt(part[4]) : 1;
        if (!on || !hostmode) {
            return;
        }
        if (mode == LISTEN && what.equals("FEC")) {
            received(body);
        }
        if (!to.equals(settings.get("MYCALL"))) {
            return;
        }
        if (what.equals("CALL")) {
            if (peer == null && !onTheAir()) {
                longPath = body.equals("1");
                link(from, false, theirLevel);
            }
            if (from.equals(peer)) {
                say("ANSWER", from, "");
            }
        } else if (what.equals("ANSWER") && from.equals(calling)) {
            calling = null;
            link(from, true, theirLevel);
        } else if (from.equals(peer)) {
            lastHeard = now();
            switch (what) {
                case "DATA" -> {
                    activity = TRAFFIC;
                    received(body);
                    commandsOf(new String(HexFormat.of().parseHex(body), StandardCharsets.ISO_8859_1));
                }
                case "OVER" -> {
                    sending = true;
                    turnShows = now() + showsTurnLateMs;
                    activity = OVER;
                }
                case "SEIZE" -> {
                    sending = false;
                    receivingSince = now();
                    activity = OVER;
                }
                case "DISC" -> {
                    linkNews("DISCONNECTED fm " + peer);
                    stop();
                }
                default -> activity = !sending && activity == TRAFFIC ? IDLE : activity;
            }
        }
    }

    /** What the linked station may do with {@code REMOTE} or {@code BOX} on (manual, 6.15 and 6.82). */
    private void commandsOf(String text) {
        boolean direct = settings.getOrDefault("BOX", "0").matches("[13]");
        if (!direct && settings.getOrDefault("REMOTE", "0").equals("0")) {
            return;
        }
        for (String one : text.toUpperCase(Locale.ROOT).split("\r")) {
            String command = one.startsWith("//") ? one.substring(2) : direct ? one : "";
            if (command.matches("CSD\\w* \\d+")) {
                settings.put("CSDELAY", command.split(" ")[1]);
                tx.add("csdelay: " + command.split(" ")[1] + "\r");
                tx.add(CHANGEOVER);
            } else if (command.matches("(V|DIR|TRX)\\w*.*")) {
                tx.add("ptc-ii simulated, " + command.toLowerCase(Locale.ROOT) + "\r");
                tx.add(CHANGEOVER);
            } else if (command.matches("RESE\\w*")) {
                clock.execute(this::restart);
            }
        }
    }

    private void link(String with, boolean caller, int theirLevel) {
        begin(ARQ);
        peer = with;
        lastPeer = with;
        sending = caller;
        confirmed = caller ? settings.get("MYCALL").length() + 2 : 0;
        receivingSince = now();
        level = Math.min(theirLevel, Integer.parseInt(settings.get("MYLEVEL")));
        lastHeard = now();
        linkNews("CONNECTED to " + with);
        if (!caller && !settings.get("CMSG").equals("0")) {
            // From the manual: it switches to sending at once.
            seize = true;
            tx.add(settings.get("CTEXT").equals(recordedText) ? CONNECT_TEXT : settings.get("CTEXT") + "\r");
        }
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }
}

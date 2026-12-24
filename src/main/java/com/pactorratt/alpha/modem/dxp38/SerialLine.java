package com.pactorratt.alpha.modem.dxp38;

import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.PortSettings;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/**
 * The cable to the modem: writes commands and text, reads what comes back, and finds the answer to each command. The
 * modem repeats a command it has carried out, or refuses it with {@code $807F} (3).
 *
 * <p><b>Flow control (2.4).</b> Text and commands go through one buffer in the modem, in the order they were sent. In
 * P-MODE it takes text out only when it can send it, and turns CTS off when 3 characters are waiting. So a command
 * behind text that can't go out has no effect, not even Immediate Abort. Three things follow from that:
 * <ul>
 * <li>Text is only written while CTS is on, a few characters at a time ({@link TextFeeder}).
 * <li>The port has to be opened without the computer's own flow control. With it, a write would wait until CTS is on,
 *     however long that takes, and everything else behind it. Nothing is lost without it: the buffer has room for
 *     1024, so a command may be written while CTS is off.
 * <li>{@link #clearInput} is the way out when a command is stuck, and HAL's own (2.2).
 * </ul>
 */
final class SerialLine {

    /** The modem's input is emptied once DTR has been off for 250 ms. A USB adapter can be a little late. */
    private static final long CLEAR_MS = 350;
    /** Until CTS can be believed again. */
    private static final long SETTLE_MS = 50;
    /**
     * A report that stopped in the middle this long ago lost its end: at 9600 baud, two bytes are 1 ms apart. Shorter
     * than the time between two questions, so that something that only sends back what it gets is never taken for a
     * modem.
     */
    private static final long GAP_MS = 500;

    /** Between two pieces of text. A USB adapter tells some 20 ms late that CTS has changed. */
    private static final long PAUSE_MS = 30;
    /** The same without CTS: about as fast as P-MODE at 100 baud, so that little piles up in the modem. */
    private static final long PAUSE_WITHOUT_CTS_MS = 500;

    /** It looks every 50 ms whether it should end. */
    private static final long READER_END_MS = 500;

    /** A command that went out, until its answer is there. */
    static final class Sent {

        private final int code;
        /** The second byte of each word behind the first. */
        private final String with;
        /** How much text went out before it. */
        private final long textBefore;
        private final long at = now();
        /** Null when it was given up: a later command has been answered, or the modem's input was cleared. */
        private final CompletableFuture<Report> answer = new CompletableFuture<>();

        private Sent(byte[] command, long textBefore) {
            code = command[1] & 0xFF;
            with = behind(command);
            this.textBefore = textBefore;
        }

        /** Waits. @return true once {@link #answer} can be asked for */
        boolean isOver(long ms) throws InterruptedException {
            try {
                answer.get(ms, TimeUnit.MILLISECONDS);
                return true;
            } catch (TimeoutException e) {
                return false;
            } catch (ExecutionException e) {
                throw new IllegalStateException(e);
            }
        }

        /** Null when there won't be one, or isn't yet. */
        Report answer() {
            return answer.getNow(null);
        }
    }

    private final ByteLink link;
    private final DebugLog debugLog;
    private final Consumer<Report> reports;
    private final Consumer<IOException> lost;
    private volatile boolean closed;
    private volatile boolean withoutCts;
    private volatile Thread reader;

    /** Held while bytes go out, so that a command is never mixed with text, and while the input is cleared. */
    private final Object writing = new Object();

    // Guarded by this.
    private final Deque<Sent> unanswered = new ArrayDeque<>();
    private boolean heardAnything;
    /** Characters of text written since the start, and how many the modem has certainly taken out of its input. */
    private long textSent;
    private long textTaken;
    private long lastHeard = now();

    /**
     * @param reports told of everything the modem says, on the reader's thread, before the command that it answers
     *                is over
     * @param lost    told once when the port fails
     */
    SerialLine(ByteLink link, DebugLog debugLog, Consumer<Report> reports, Consumer<IOException> lost) {
        this.link = link;
        this.debugLog = debugLog;
        this.reports = reports;
        this.lost = lost;
    }

    /** @param where without flow control: see above */
    void open(PortSettings where) throws IOException {
        link.open(where);
        Thread thread = new Thread(this::read, "dxp38-read");
        thread.setDaemon(true);
        reader = thread;
        thread.start();
    }

    boolean isOpen() {
        return !closed && link.isOpen();
    }

    /** Waits a moment for the reader to end, so that it can't take the first answer of the next connection. */
    void close() {
        closed = true;
        link.close();
        synchronized (this) {
            giveUpUnanswered();
        }
        Thread reading = reader;
        if (reading != null && reading != Thread.currentThread()) {
            try {
                reading.join(READER_END_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** False as long as not one byte has come. */
    synchronized boolean hasHeard() {
        return heardAnything;
    }

    // ---- commands

    /** Sends one and returns at once. @param command as {@link Command} makes it */
    Sent send(byte[] command) throws IOException {
        synchronized (writing) {
            Sent sent;
            synchronized (this) {
                sent = new Sent(command, textSent);
                unanswered.add(sent);
            }
            link.write(command);
            return sent;
        }
    }

    /** The second byte of each word behind the first. */
    static String behind(byte[] command) {
        StringBuilder with = new StringBuilder();
        for (int i = 3; i < command.length; i += 2) {
            with.append((char) (command[i] & 0xFF));
        }
        return with.toString();
    }

    private synchronized String sentWith(int code) {
        return unanswered.stream().filter(sent -> sent.code == code).findFirst().map(sent -> sent.with).orElse("");
    }

    /** True while an earlier one of this kind has no answer yet. */
    synchronized boolean isWaitingFor(Command command) {
        return unanswered.stream().anyMatch(sent -> sent.code == command.code);
    }

    /** How long the modem has said nothing at all, though a command is waiting for its answer. */
    synchronized long silentMs() {
        return unanswered.isEmpty() ? 0 : now() - Math.max(unanswered.getFirst().at, lastHeard);
    }

    /** The modem works through its input in order, so what came before this command is done too, text included. */
    private synchronized void answered(Report report) {
        int code = report.code() == Report.REFUSED ? report.value(0) : report.code();
        if (unanswered.stream().noneMatch(sent -> sent.code == code)) {
            return;
        }
        while (true) {
            Sent sent = unanswered.removeFirst();
            boolean itself = sent.code == code;
            sent.answer.complete(itself ? report : null);
            if (itself) {
                textTaken = Math.max(textTaken, sent.textBefore);
                return;
            }
        }
    }

    private void giveUpUnanswered() {
        unanswered.forEach(sent -> sent.answer.complete(null));
        unanswered.clear();
    }

    // ---- text

    /** @param characters how many there are in {@code piece}, which can be longer because of {@code $81} */
    void text(byte[] piece, int characters) throws IOException {
        synchronized (writing) {
            synchronized (this) {
                textSent += characters;
            }
            link.write(piece);
        }
    }

    /** Whether the modem has room for a few characters. */
    boolean takesText() {
        return withoutCts || link.clearToSend();
    }

    long pauseMs() {
        return withoutCts ? PAUSE_WITHOUT_CTS_MS : PAUSE_MS;
    }

    /** For a cable that doesn't have the wire: from now on, text goes by the clock. */
    void doWithoutCts() {
        withoutCts = true;
    }

    /** True unless the modem has answered a command since the last text, and so must have taken all of that. */
    synchronized boolean hasTextLeft() {
        return textSent > textTaken;
    }

    /** The same, or CTS shows it. What is still in the modem's input holds up commands. */
    boolean mayHoldText() {
        return hasTextLeft() || !takesText();
    }

    /**
     * Empties the modem's input with DTR, so that the next command is carried out at once (2.2). Text and commands that
     * were still in it are lost. A link stays up: E2005 only says that the input is cleared.
     *
     * @param why for the log, which has no other sign of it
     */
    void clearInput(String why) throws InterruptedException {
        synchronized (writing) {
            debugLog.info("DTR off for " + CLEAR_MS + " ms to clear the modem's input: " + why);
            try {
                link.dataTerminalReady(false);
                Thread.sleep(CLEAR_MS);
            } catch (IOException e) {
                debugLog.info("DTR couldn't be switched, so the input wasn't cleared: " + e.getMessage());
                return;
            } finally {
                // Also when this is cancelled: with DTR off, the modem would never take another command.
                dtrOn();
            }
            Thread.sleep(SETTLE_MS);
            synchronized (this) {
                textTaken = textSent;
                giveUpUnanswered();
            }
        }
    }

    private void dtrOn() {
        try {
            link.dataTerminalReady(true);
        } catch (IOException e) {
            debugLog.info("DTR couldn't be switched on: " + e.getMessage());
        }
    }

    // ---- reading

    private void read() {
        byte[] bytes = new byte[256];
        ReportReader reader = new ReportReader(this::sentWith);
        try {
            while (!closed) {
                int n = link.read(bytes);
                if (n < 0) {
                    throw new IOException("The port was closed.");
                }
                if (n == 0) {
                    if (quietMs() > GAP_MS) {
                        reader.giveUp(this::heard);
                    }
                    continue;
                }
                synchronized (this) {
                    lastHeard = now();
                    heardAnything = true;
                }
                reader.read(bytes, n, this::heard);
            }
        } catch (IOException e) {
            if (!closed) {
                lost.accept(e);
            }
        }
    }

    private synchronized long quietMs() {
        return now() - lastHeard;
    }

    private void heard(Report report) {
        try {
            reports.accept(report);
        } catch (RuntimeException e) {
            // Whatever the modem says that nobody expected, the reader has to go on.
            debugLog.info("What to do with " + Command.shown(report.code() & 0xFF) + " wasn't clear: " + e);
        }
        if (report.code() < Report.TEXT) {
            answered(report);
        }
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }
}

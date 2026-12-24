package com.pactorratt.alpha.modem.dxp38;

import com.pactorratt.alpha.util.DebugLog;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;

/**
 * Holds the text that waits to be sent, and gives it to the modem as it makes room, a few characters at a time.
 *
 * <p>So hardly any text is ever in the modem, which has two uses. It can still be dropped here, because the modem has
 * no command for that. And it can't get in the way of a command ({@link SerialLine}).
 *
 * <p>A command for after the text waits here too, in its place behind it.
 */
final class TextFeeder {

    /** What it has to know about the link. Asked all the time, so it must be quick. */
    interface Turn {

        /** This end may send text now. Otherwise text would stay in the modem's input and block it. */
        boolean ours();

        /** Another number each time the turn changes. */
        int number();

        /** Another number each time a link or an FEC send starts or ends. Text is only for the one it was given in. */
        int session();

        /** A command that ends the turn has gone out. */
        void ending(Command with);
    }

    /** With CTS on, the modem has 2 characters waiting at most, and room for many more (2.4). */
    private static final int PIECE = 3;
    private static final long LOOK_MS = 10;
    /** When the modem has taken nothing for this long, the log says so: CTS doesn't show there by itself. */
    private static final long LONG_WAIT_MS = 10_000;

    /** A character as it goes to the modem, or a command. */
    private record Next(byte[] bytes, Command command) {
    }

    private final SerialLine line;
    private final Turn turn;
    private final DebugLog debugLog;
    private final Consumer<IOException> lost;

    // Guarded by this.
    private final Deque<Next> waiting = new ArrayDeque<>();
    private int session;
    private boolean stopped;
    /** The turn that was given up with a command from here. Nothing follows it until the modem has acted on it. */
    private int endedTurn = -1;

    TextFeeder(SerialLine line, Turn turn, DebugLog debugLog, Consumer<IOException> lost) {
        this.line = line;
        this.turn = turn;
        this.debugLog = debugLog;
        this.lost = lost;
    }

    void start() {
        Thread thread = new Thread(this::feed, "dxp38-text");
        thread.setDaemon(true);
        thread.start();
    }

    synchronized void stop() {
        stopped = true;
        waiting.clear();
        notifyAll();
    }

    /**
     * @param text as {@link #characters} makes it; may be empty
     * @param then a command for after it, or null
     */
    synchronized void add(byte[] text, Command then) {
        if (stopped) {
            return;
        }
        dropOld();
        for (byte b : text) {
            // These two would be the start of something else (2.3).
            boolean escaped = b == (byte) 0x80 || b == (byte) 0x81;
            waiting.add(new Next(escaped ? new byte[] {(byte) 0x81, b} : new byte[] {b}, null));
        }
        if (then != null) {
            waiting.add(new Next(then.bytes(), then));
        }
        notifyAll();
    }

    /** Drops what hasn't gone to the modem yet. Once this returns, none of it will. */
    synchronized void clear() {
        waiting.clear();
        endedTurn = -1;
    }

    /** What was for a link or an FEC send that is over must not go out with the next one. */
    private void dropOld() {
        if (session != turn.session()) {
            clear();
            session = turn.session();
        }
    }

    /**
     * The text as the modem gets it: a CR after each line, the last included, and one byte for each character. The
     * modem passes all 256 on unchanged (2.3, and {@code $80CC} in 3.3).
     */
    static byte[] characters(String text) {
        String lines = text.replace("\r\n", "\r").replace('\n', '\r');
        return (lines.isEmpty() || lines.endsWith("\r") ? lines : lines + "\r").getBytes(StandardCharsets.ISO_8859_1);
    }

    private void feed() {
        long offSince = 0;
        boolean told = false;
        try {
            while (awaitSomething()) {
                boolean ours = turn.ours();
                boolean room = line.takesText();
                if (ours && !room) {
                    offSince = offSince == 0 ? now() : offSince;
                    if (!told && now() - offSince > LONG_WAIT_MS) {
                        told = true;
                        debugLog.info("CTS has been off for " + LONG_WAIT_MS / 1000 + " s, so the modem gets no text. "
                                + waiting() + " characters are waiting here.");
                    }
                } else {
                    if (told) {
                        debugLog.info(room ? "CTS is on again" : "The turn is over, and CTS is still off");
                    }
                    offSince = 0;
                    told = false;
                }
                Thread.sleep(ours && room && sendNext() ? line.pauseMs() : LOOK_MS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            lost.accept(e);
        }
    }

    private synchronized int waiting() {
        return waiting.size();
    }

    /** @return false once it is stopped */
    private synchronized boolean awaitSomething() throws InterruptedException {
        dropOld();
        while (waiting.isEmpty() && !stopped) {
            wait();
        }
        return !stopped;
    }

    /**
     * A command, or up to {@link #PIECE} characters. Holds the lock while it writes, so that what {@link #clear}
     * dropped can't go out after it.
     *
     * @return false when there is nothing that may go now
     */
    private synchronized boolean sendNext() throws IOException {
        dropOld();
        if (waiting.isEmpty() || !turn.ours() || turn.number() == endedTurn) {
            return false;
        }
        Command command = waiting.getFirst().command();
        if (command != null) {
            endedTurn = turn.number();
            line.send(waiting.removeFirst().bytes());
            turn.ending(command);
            return true;
        }
        ByteArrayOutputStream piece = new ByteArrayOutputStream();
        int characters = 0;
        while (characters < PIECE && !waiting.isEmpty() && waiting.getFirst().command() == null) {
            piece.writeBytes(waiting.removeFirst().bytes());
            characters++;
        }
        line.text(piece.toByteArray(), characters);
        return true;
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }
}

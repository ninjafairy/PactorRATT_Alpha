package com.pactorratt.alpha.modem.dragon;

import com.pactorratt.alpha.modem.dragon.CrcPacket.Received;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The PC's side of CRC-Hostmode. The modem never speaks unasked: each packet to it gets exactly one back, so
 * whoever asks also reads the answer, and nobody else listens. Any thread may ask.
 */
final class HostLink {

    /** Lists the channels that have something new. */
    private static final int NEWS_CHANNEL = 255;
    /** With {@code STATUS} 2, the modem lists it too after each change, until somebody has asked for the status. */
    static final int STATUS_CHANNEL = 254;
    /**
     * Not in the manual. Another program's author found that newer P4dragon firmware has a log of its own here, and
     * that it can come instead of the list when that is asked for. Taken for a wrong answer, it would end the
     * connection: the modem gives the same one to each repeat.
     */
    private static final int LOG_CHANNEL = 248;
    /** A time, in seconds. The text follows. */
    private static final int LOG_TIME_BYTES = 4;

    /** The manual says at least 250 ms, but some commands keep the modem busy for about a second. */
    private static final long ANSWER_MS = 1_500;
    private static final int TRIES = 5;

    private final ByteLink port;
    private final DebugLog debugLog;
    private final ReentrantLock turn = new ReentrantLock(true);
    private final byte[] buffer = new byte[1024];
    private int counter;
    private boolean first = true;
    private volatile Status known;
    /** An answer to an earlier try may still be on its way. */
    private boolean late;

    HostLink(ByteLink port, DebugLog debugLog) {
        this.port = port;
        this.debugLog = debugLog;
    }

    /** After entering Hostmode, when the modem's counter isn't known. */
    void restart() {
        first = true;
        late = false;
    }

    /** True when the modem is in CRC-Hostmode. Changes nothing. */
    boolean answers() throws IOException, InterruptedException {
        restart();
        return exchange(NEWS_CHANNEL, CrcPacket.COMMAND, ascii("G"), 2) != null;
    }

    Received command(int channel, String command) throws IOException, InterruptedException {
        Received reply = ask(channel, CrcPacket.COMMAND, ascii(command));
        debugLog.host("TX", "ch " + channel + " " + command + " -> " + reply.code()
                + (reply.data().length == 0 ? "" : " " + reply.text()));
        return reply;
    }

    /** @param data at most {@link CrcPacket#MAX_DATA} */
    Received text(int channel, byte[] data) throws IOException, InterruptedException {
        Received reply = ask(channel, CrcPacket.TEXT, data);
        debugLog.host("TX", "ch " + channel + " " + data.length + " bytes of text -> " + reply.code()
                + (reply.data().length == 0 ? "" : " " + reply.text()));
        return reply;
    }

    /** What the driver asks for itself, so it isn't in the log. */
    String question(int channel, String command) throws IOException, InterruptedException {
        return ask(channel, CrcPacket.COMMAND, ascii(command)).text();
    }

    /** The channels that have something new. */
    int[] news() throws IOException, InterruptedException {
        Received answer = ask(NEWS_CHANNEL, CrcPacket.COMMAND, ascii("G"));
        if (answer.channel() == LOG_CHANNEL) {
            String text = answer.text();
            debugLog.info("The modem's own log: " + text.substring(Math.min(LOG_TIME_BYTES, text.length())).strip());
            return new int[0];
        }
        byte[] listed = answer.data();
        int[] channels = new int[listed.length];
        for (int i = 0; i < listed.length; i++) {
            channels[i] = (listed[i] & 0xFF) - 1;
        }
        return channels;
    }

    /** The next thing a channel has. {@link CrcPacket#OK} when it has nothing more. */
    Received next(int channel) throws IOException, InterruptedException {
        return ask(channel, CrcPacket.COMMAND, ascii("G"));
    }

    /**
     * Has the modem leave Hostmode. A real PTC-II answers this too, but that isn't sure of a P4dragon, so only its
     * prompt tells whether it did.
     */
    void leave(int channel) throws IOException, InterruptedException {
        Received reply = exchange(channel, CrcPacket.COMMAND, ascii("JHOST0"), 1);
        debugLog.host("TX", "ch " + channel + " JHOST0 -> " + (reply == null ? "no answer" : reply.code()));
    }

    Status status() throws IOException, InterruptedException {
        Status now = Status.of(ask(STATUS_CHANNEL, CrcPacket.COMMAND, ascii("G3")).data());
        known = now;
        return now;
    }

    /** The last answer to that, whoever asked, or null. */
    Status known() {
        return known;
    }

    private Received ask(int channel, int code, byte[] data) throws IOException, InterruptedException {
        Received reply = exchange(channel, code, data, TRIES);
        if (reply == null) {
            throw new IOException("The modem stopped answering.");
        }
        return reply;
    }

    /** @return null when no try got an answer */
    private Received exchange(int channel, int code, byte[] data, int tries) throws IOException, InterruptedException {
        turn.lockInterruptibly();
        try {
            byte[] packet = CrcPacket.toModem(channel, code | counter | (first ? CrcPacket.ALWAYS_NEW : 0), data);
            for (int i = 0; i < tries; i++) {
                if (late) {
                    drain();
                }
                port.write(packet);
                Received reply = read(channel);
                if (reply != null) {
                    counter ^= CrcPacket.COUNTER;
                    first = false;
                    return reply;
                }
                late = true;
                debugLog.info("No good answer on channel " + channel + " (try " + (i + 1) + ")");
            }
            // It may have got this one all the same, and must not take the next for a repeat.
            first = true;
            return null;
        } finally {
            turn.unlock();
        }
    }

    /** @return null when the packet has to be sent again */
    private Received read(int channel) throws IOException {
        CrcPacket.Parser parser = new CrcPacket.Parser();
        long started = System.nanoTime();
        while (System.nanoTime() - started < ANSWER_MS * 1_000_000) {
            int n = readPort();
            for (int i = 0; i < n; i++) {
                Received got = parser.feed(buffer[i]);
                if (got == null) {
                    continue;
                }
                if (got.kind() != Received.Kind.REPLY) {
                    return null;
                }
                // Any other channel is the answer to something before.
                if (got.channel() == channel || channel == NEWS_CHANNEL && got.channel() == LOG_CHANNEL) {
                    return got;
                }
            }
        }
        return null;
    }

    private void drain() throws IOException {
        for (int i = 0; i < 20 && readPort() > 0; i++) {
            // Dropped.
        }
        late = false;
    }

    private int readPort() throws IOException {
        int n = port.read(buffer);
        if (n < 0) {
            throw new IOException("The connection to the modem was closed.");
        }
        return n;
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }
}

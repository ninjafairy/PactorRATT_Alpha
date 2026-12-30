package com.pactorratt.alpha.modem.ptc2usb;

import com.pactorratt.alpha.modem.TrafficReader;
import com.pactorratt.alpha.modem.ptc2usb.CrcPacket.Received;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * One message per packet for the Debug Monitor. The questions the driver asks all the time are left out, and so
 * are their answers, unless there is something in them: news on a channel, or a status that has changed.
 * Received bytes outside a packet, such as the modem's prompt, are a message of their own.
 */
final class HostTraffic implements TrafficReader {

    private static final int FIRST_VIRTUAL_CHANNEL = 254;

    private CrcPacket.Parser received = new CrcPacket.Parser();
    private final ByteArrayOutputStream raw = new ByteArrayOutputStream();
    private boolean polled;
    /** The last was a question about a changeover, so its answer has text. */
    private boolean counted;
    private byte[] lastStatus = {};

    @Override
    public synchronized List<byte[]> read(boolean transmit, byte[] bytes) {
        if (transmit) {
            counted = isCommand(bytes, "L") || isCommand(bytes, "%T");
            polled = counted || isPoll(bytes);
            return polled ? List.of() : List.of(bytes);
        }
        List<byte[]> messages = new ArrayList<>();
        for (byte b : bytes) {
            boolean wasIdle = received.idle();
            Received got = received.feed(b);
            if (wasIdle && !received.idle()) {
                takeRaw(messages);
            }
            raw.write(b);
            if (got == null) {
                continue;
            }
            if (got.kind() == Received.Kind.REPLY && isClutter(got)) {
                raw.reset();
            } else {
                takeRaw(messages);
            }
        }
        return messages;
    }

    @Override
    public synchronized List<byte[]> quiet() {
        List<byte[]> messages = new ArrayList<>();
        takeRaw(messages);
        // Also half a packet that never got its end, so that it doesn't swallow the next one.
        received = new CrcPacket.Parser();
        return messages;
    }

    /** {@code G} alone or with a number, as a whole packet: header, channel, code, length and the command. */
    private static boolean isPoll(byte[] packet) {
        return packet.length > 5 && packet[0] == (byte) 0xAA && packet[1] == (byte) 0xAA
                && (packet[3] & 0x0F) == CrcPacket.COMMAND && packet[5] == 'G' && packet[4] <= 1;
    }

    private static boolean isCommand(byte[] packet, String command) {
        return packet.length > 4 + command.length() && packet[0] == (byte) 0xAA && packet[1] == (byte) 0xAA
                && (packet[3] & 0x0F) == CrcPacket.COMMAND && packet[4] == command.length() - 1
                && new String(packet, 5, command.length(), StandardCharsets.ISO_8859_1).equals(command);
    }

    private boolean isClutter(Received got) {
        if (!polled) {
            return false;
        }
        if (counted) {
            return true;
        }
        if (got.channel() == FIRST_VIRTUAL_CHANNEL && !Arrays.equals(lastStatus, got.data())) {
            lastStatus = got.data();
            return false;
        }
        return got.channel() >= FIRST_VIRTUAL_CHANNEL || got.code() == CrcPacket.OK;
    }

    private void takeRaw(List<byte[]> messages) {
        if (raw.size() > 0) {
            messages.add(raw.toByteArray());
            raw.reset();
        }
    }
}

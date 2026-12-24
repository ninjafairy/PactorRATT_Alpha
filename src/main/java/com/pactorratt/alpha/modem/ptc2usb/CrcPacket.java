package com.pactorratt.alpha.modem.ptc2usb;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * The packets of CRC-Hostmode (manual, 10.9): {@code AA AA}, then the channel, a code, the data and a CRC.
 * Every {@code AA} after the header is followed by a {@code 00} that isn't part of the data.
 */
final class CrcPacket {

    // What the PC sends, in the low bits of the code.
    static final int TEXT = 0;
    static final int COMMAND = 1;
    /** Flips with every new packet, so the modem can tell a repeat. */
    static final int COUNTER = 0x80;
    /** Has the modem take the packet as new whatever the counter says. */
    static final int ALWAYS_NEW = 0x40;

    /** The most data one packet can hold. */
    static final int MAX_DATA = 256;

    // What the modem answers with.
    static final int OK = 0;
    static final int ANSWER = 1;
    static final int REFUSED = 2;
    static final int LINK_NEWS = 3;
    static final int HEARD = 6;
    static final int RECEIVED = 7;

    private static final int HEADER = 0xAA;
    private static final int REPEAT_PLEASE = 0x55;

    private CrcPacket() {
    }

    /** What came from the modem. The channel, code and data only mean something for {@code REPLY}. */
    record Received(Kind kind, int channel, int code, byte[] data) {

        enum Kind {
            REPLY,
            /** The modem got a damaged packet and wants it again. */
            REPEAT,
            DAMAGED
        }

        String text() {
            return new String(data, StandardCharsets.ISO_8859_1);
        }
    }

    /** @param code with its flags */
    static byte[] toModem(int channel, int code, byte[] data) {
        if (data.length == 0 || data.length > MAX_DATA) {
            throw new IllegalArgumentException(data.length + " bytes in one packet");
        }
        byte[] body = new byte[data.length + 5];
        body[0] = (byte) channel;
        body[1] = (byte) code;
        body[2] = (byte) (data.length - 1);
        System.arraycopy(data, 0, body, 3, data.length);
        return finished(body);
    }

    /** Fills in the CRC, which goes in the last two bytes, and adds the header and the extra zeros. */
    static byte[] finished(byte[] body) {
        int crc = crc(body, body.length - 2);
        body[body.length - 2] = (byte) crc;
        body[body.length - 1] = (byte) (crc >> 8);
        ByteArrayOutputStream out = new ByteArrayOutputStream(body.length + 4);
        out.write(HEADER);
        out.write(HEADER);
        for (byte b : body) {
            out.write(b);
            if ((b & 0xFF) == HEADER) {
                out.write(0);
            }
        }
        return out.toByteArray();
    }

    /** As in the manual's example (10.9.8). Elsewhere it is called CRC-16/X-25. */
    static int crc(byte[] data, int length) {
        int crc = 0xFFFF;
        for (int i = 0; i < length; i++) {
            crc ^= data[i] & 0xFF;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 1) != 0 ? crc >>> 1 ^ 0x8408 : crc >>> 1;
            }
        }
        return crc ^ 0xFFFF;
    }

    /** Puts received bytes together into packets, however they arrive. */
    static final class Parser {

        /** Longer than any packet, so a lost end can't swallow what follows. */
        private static final int MAX_BODY = MAX_DATA + 6;

        private final ByteArrayOutputStream body = new ByteArrayOutputStream();
        private boolean reading;
        /** The last byte was the first half of a header, or a data byte that a zero must follow. */
        private boolean halfway;

        /** False while a packet is being read. */
        boolean idle() {
            return !reading && !halfway;
        }

        /** @return what this byte completes, or null */
        Received feed(byte next) {
            int b = next & 0xFF;
            if (!reading) {
                if (b != HEADER) {
                    halfway = false;
                } else if (halfway) {
                    start();
                } else {
                    halfway = true;
                }
                return null;
            }
            if (halfway) {
                halfway = false;
                if (b == 0) {
                    return add(HEADER);
                }
                boolean repeat = b == REPEAT_PLEASE && body.size() == 0;
                if (b == HEADER) {
                    start();
                } else {
                    reading = false;
                }
                return new Received(repeat ? Received.Kind.REPEAT : Received.Kind.DAMAGED, 0, 0, new byte[0]);
            }
            if (b == HEADER) {
                halfway = true;
                return null;
            }
            return add(b);
        }

        private void start() {
            reading = true;
            halfway = false;
            body.reset();
        }

        private Received add(int b) {
            body.write(b);
            byte[] got = body.toByteArray();
            int end = got.length < 2 ? -1 : endOfData(got);
            if (end < 0 || got.length < end + 2) {
                if (got.length > MAX_BODY) {
                    reading = false;
                    return new Received(Received.Kind.DAMAGED, 0, 0, new byte[0]);
                }
                return null;
            }
            reading = false;
            int crc = got[end] & 0xFF | (got[end + 1] & 0xFF) << 8;
            int code = got[1] & 0x0F;
            if (crc != crc(got, end) || code > 8) {
                return new Received(Received.Kind.DAMAGED, 0, 0, new byte[0]);
            }
            byte[] data = code == 0 ? new byte[0]
                    : code <= 5 ? Arrays.copyOfRange(got, 2, end - 1)
                    : Arrays.copyOfRange(got, 3, end);
            return new Received(Received.Kind.REPLY, got[0] & 0xFF, code, data);
        }

        /**
         * Where the CRC starts, or -1 when that isn't known yet. Codes 1 to 5 end in a zero, later ones have a length.
         */
        private static int endOfData(byte[] got) {
            int code = got[1] & 0x0F;
            if (code == 0 || code > 8) {
                return 2;
            }
            if (code > 5) {
                return got.length < 3 ? -1 : 3 + (got[2] & 0xFF) + 1;
            }
            for (int i = 2; i < got.length; i++) {
                if (got[i] == 0) {
                    return i + 1;
                }
            }
            return -1;
        }
    }
}

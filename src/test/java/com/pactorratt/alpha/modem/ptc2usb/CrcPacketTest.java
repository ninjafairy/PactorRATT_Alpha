package com.pactorratt.alpha.modem.ptc2usb;

import com.pactorratt.alpha.modem.ptc2usb.CrcPacket.Received;
import com.pactorratt.alpha.modem.ptc2usb.CrcPacket.Received.Kind;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrcPacketTest {

    private static final HexFormat HEX = HexFormat.ofDelimiter(" ").withUpperCase();
    private static final Path RECORDINGS = Path.of("src/test/resources");

    /** The manual's example (10.9.8), and what a real PTC-II was sent and understood. */
    @Test
    void theCrcIsTheManualsOne() {
        assertEquals(153 << 8 | 213, CrcPacket.crc(new byte[] {4, 1, 1, 71, 71}, 5));
        assertEquals("AA AA FF 41 00 47 1D 53", HEX.formatHex(CrcPacket.toModem(255,
                CrcPacket.COMMAND | CrcPacket.ALWAYS_NEW, new byte[] {'G'})));
    }

    @Test
    void aByteLikeTheHeaderGetsAZeroAfterIt() {
        assertEquals("AA AA 1F 00 02 41 AA 00 42 F3 DE",
                HEX.formatHex(CrcPacket.toModem(31, CrcPacket.TEXT, new byte[] {0x41, (byte) 0xAA, 0x42})));
        Received got = only(CrcPacket.finished(HEX.parseHex("1F 07 02 41 AA 42 00 00")));
        assertEquals(Kind.REPLY, got.kind());
        assertEquals(31, got.channel());
        assertEquals(CrcPacket.RECEIVED, got.code());
        assertArrayEquals(new byte[] {0x41, (byte) 0xAA, 0x42}, got.data());
    }

    @Test
    void eachKindOfReply() {
        assertEquals("", only(CrcPacket.finished(HEX.parseHex("1F 00 00 00"))).text());
        assertEquals("AB", only(CrcPacket.finished(HEX.parseHex("1F 01 41 42 00 00 00"))).text());
        assertEquals("", only(CrcPacket.finished(HEX.parseHex("FF 01 00 00 00"))).text());
        byte[] most = new byte[256 + 5];
        most[0] = 31;
        most[1] = CrcPacket.RECEIVED;
        most[2] = (byte) 255;
        assertEquals(256, only(CrcPacket.finished(most)).data().length);
        assertEquals(Kind.REPEAT, only(HEX.parseHex("AA AA AA 55")).kind());
    }

    @Test
    void damageIsNoticedAndTheNextPacketIsRead() {
        byte[] good = CrcPacket.finished(HEX.parseHex("1F 01 41 42 00 00 00"));
        for (int i = 2; i < good.length; i++) {
            byte[] bad = good.clone();
            bad[i] ^= 0x10;
            List<Received> got = all(join(bad, good, good));
            assertTrue(got.stream().filter(r -> r.kind() == Kind.REPLY).allMatch(r -> r.text().equals("AB")), "byte " + i);
            assertEquals(Kind.REPLY, got.getLast().kind(), "byte " + i);
        }
        // Cut short, then a new one.
        assertEquals("AB", all(join(java.util.Arrays.copyOf(good, 5), good)).getLast().text());
        assertEquals("AB", all(join("cmd: ".getBytes(StandardCharsets.US_ASCII), good)).getLast().text());
    }

    /**
     * Every packet recorded with a real PTC-II and PTC-IIe has a good CRC, both ways: the first contact, and all links
     * and FEC. The PTC-IIusb's manual describes the same packets.
     */
    @Test
    void everythingTheRealModemSentIsUnderstood() throws IOException {
        int replies = 0;
        try (Stream<Path> files = Files.walk(RECORDINGS)) {
            for (Path file : files.filter(f -> f.toString().matches(".*ptc2-.*(\\.log|-[AB]\\.txt)")).toList()) {
                CrcPacket.Parser parser = new CrcPacket.Parser();
                for (String line : Files.readAllLines(file)) {
                    String[] part = line.split(" ", 3);
                    if (part.length < 3 || !part[2].matches("[0-9A-F]{2}( [0-9A-F]{2})*")) {
                        continue;
                    }
                    byte[] bytes = HEX.parseHex(part[2]);
                    if (part[1].equals("TX") && bytes.length > 4 && bytes[0] == (byte) 0xAA) {
                        byte[] body = unstuffed(bytes);
                        assertArrayEquals(bytes, CrcPacket.toModem(body[0] & 0xFF, body[1] & 0xFF,
                                java.util.Arrays.copyOfRange(body, 3, body.length - 2)), file + ": " + line);
                    }
                    for (byte b : part[1].equals("RX") ? bytes : new byte[0]) {
                        Received got = parser.feed(b);
                        if (got != null) {
                            assertEquals(Kind.REPLY, got.kind(), file + ": " + line);
                            replies++;
                        }
                    }
                }
            }
        }
        assertTrue(replies > 20_000, "only " + replies);
    }

    private static byte[] unstuffed(byte[] packet) {
        List<Byte> out = new ArrayList<>();
        for (int i = 2; i < packet.length; i++) {
            out.add(packet[i]);
            if (packet[i] == (byte) 0xAA) {
                i++;
            }
        }
        byte[] body = new byte[out.size()];
        for (int i = 0; i < body.length; i++) {
            body[i] = out.get(i);
        }
        return body;
    }

    private static byte[] join(byte[]... parts) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    private static Received only(byte[] bytes) {
        List<Received> got = all(bytes);
        assertEquals(1, got.size());
        return got.getFirst();
    }

    private static List<Received> all(byte[] bytes) {
        CrcPacket.Parser parser = new CrcPacket.Parser();
        List<Received> out = new ArrayList<>();
        for (byte b : bytes) {
            Received got = parser.feed(b);
            if (got != null) {
                out.add(got);
            }
        }
        return out;
    }
}

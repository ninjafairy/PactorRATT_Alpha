package com.pactorratt.alpha.modem.pk232;

import com.pactorratt.alpha.hostmode.HostFrameCodec;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HostTrafficReaderTest {

    private final HostTrafficReader reader = new HostTrafficReader();

    private static byte[] block(int ctl, String payload) {
        return HostFrameCodec.encodeBlock(ctl, payload.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static List<String> hex(List<byte[]> messages) {
        return messages.stream().map(HostFrameCodec::toHex).toList();
    }

    /** One line for each block, however its bytes arrive, and none for the constant polling. */
    @Test
    void blocksAreWholeAndPollsAreLeftOut() {
        List<byte[]> messages = new ArrayList<>();
        for (byte[] sent : List.of(block(0x50, "3"), block(0x4F, "OPPN1R1000"), block(0x3F, "CQ CQ"))) {
            for (byte b : sent) {
                messages.addAll(reader.read(false, new byte[] {b}));
            }
        }
        assertEquals(hex(List.of(block(0x50, "3"), block(0x3F, "CQ CQ"))), hex(messages));
        assertEquals(List.of(), reader.read(true, block(0x4F, "OP")));
        assertEquals(1, reader.read(true, block(0x4F, "TC")).size());
    }

    @Test
    void textOutsideABlockIsShownOnceItIsQuiet() {
        byte[] prompt = "cmd:".getBytes(StandardCharsets.US_ASCII);
        assertEquals(List.of(), reader.read(false, prompt));
        assertEquals(hex(List.of(prompt)), hex(reader.quiet()));
        // Half a block is dropped then, so that it doesn't swallow the next.
        reader.read(false, new byte[] {0x01, 0x50});
        assertEquals(List.of(), reader.quiet());
        assertEquals(hex(List.of(block(0x50, "1"))), hex(reader.read(false, block(0x50, "1"))));
    }
}

package com.pactorratt.alpha.modem.pk232;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class Pk232ReplyTest {

    @Test
    void onAndOffWithOrWithoutTheName() {
        for (String on : List.of("Y", "ON", " y ", "XMITOK ON", "xmitok on")) {
            assertEquals(Boolean.TRUE, Pk232ModemDriver.onOff("XMITOK", on), on);
        }
        for (String off : List.of("N", "OFF", " n ", "XMITOK OFF", "XMITOKOFF")) {
            assertEquals(Boolean.FALSE, Pk232ModemDriver.onOff("XMITOK", off), off);
        }
        for (String unknown : List.of("", "   ", "XMITOK", "?")) {
            assertNull(Pk232ModemDriver.onOff("XMITOK", unknown), unknown);
        }
        assertNull(Pk232ModemDriver.onOff("XMITOK", null));
    }
}

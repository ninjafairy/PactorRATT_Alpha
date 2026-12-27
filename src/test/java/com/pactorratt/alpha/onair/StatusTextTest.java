package com.pactorratt.alpha.onair;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StatusTextTest {

    @Test
    void keepsLettersDigitsAndTheMarksTheOwnerPicked() {
        String all = "AZaz09 .,?!'-:/()@#+=%*";
        assertEquals(all, StatusText.allowed(all));
        assertEquals("b100W/b hi xy", StatusText.allowed("<b>100W</b> \"hi\"; x&y"));
        assertEquals("", StatusText.allowed("\\^~`|{}[]_$"));
        assertEquals("Mnchen 5W", StatusText.allowed("M\u00fcnchen 5W\u20ac"));
    }

    @Test
    void isOneLineOfAtMostSixtyWithoutSpacesAround() {
        assertEquals("two lines", StatusText.tidy("  two\r\n\tlines  "));
        assertEquals("", StatusText.tidy(" <> "));
        assertEquals("", StatusText.tidy(null));
        assertEquals("x".repeat(60), StatusText.tidy("x".repeat(70)));
        assertEquals("x".repeat(59), StatusText.tidy("x".repeat(59) + " y"));
    }
}

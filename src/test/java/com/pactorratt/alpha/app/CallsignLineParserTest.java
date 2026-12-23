package com.pactorratt.alpha.app;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CallsignLineParserTest {

    @Test
    void callsAfterDeAreHeardAndTheRestMentioned() {
        CallsignLineParser.Hits hits = CallsignLineParser.parse("CQ CQ de WA6HVC, saw KE6O earlier (made N7ML)");
        assertEquals(List.of("WA6HVC"), hits.heard);
        assertEquals(List.of("KE6O", "N7ML"), hits.mentioned);
    }

    /** The examples in the method's own comment. */
    @Test
    void aCallIsListedAfterThreeInARowOrAMatchingFive() {
        assertEquals("N0ZZZ", CallsignLineParser.promoteConnect(List.of("N0ZZZ", "N0ZZZ", "N0ZZZ")));
        assertEquals("WA6HV", CallsignLineParser.promoteConnect(List.of("WA6", "WA6HV", "WA", "WA6HV", "WA6H")));
        assertNull(CallsignLineParser.promoteConnect(List.of("WA6HVC", "KE6O", "WA6HVC", "WA6", "WA")));
        assertNull(CallsignLineParser.promoteConnect(List.of("N0ZZZ", "N0ZZZ")));
    }
}

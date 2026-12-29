package com.pactorratt.alpha.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class BuddyTest {

    private static String label(String call, String name, String note, int columns) {
        return new Buddy(call, name, note).listLabel(10, columns);
    }

    @Test
    void notesStartInTheSameColumn() {
        assertEquals("KJ7RBS      Jadon      Mornings on 20 m", label("KJ7RBS", "Jadon", "Mornings on 20 m", 80));
        assertEquals("N7ML        Bob from\u2026  PK-900", label("N7ML", "Bob from Boston", "PK-900", 80));
        assertEquals("N7ML        Bob Boston PK-900", label("N7ML", "Bob Boston", "PK-900", 80));
        assertEquals("WX1AAA                 Hamfest", label("WX1AAA", "", "Hamfest", 80));
    }

    @Test
    void whatDoesNotFitEndsInAnEllipsis() {
        assertEquals("KJ7RBS      Jadon      Morn\u2026", label("KJ7RBS", "Jadon", "Mornings on 20 m", 28));
        assertEquals("KJ7RBS      Jadon", label("KJ7RBS", "Jadon", "", 17));
        assertEquals("KJ7RBS", label("KJ7RBS", "", "", 80));
    }

    @Test
    void theTipHasTheWholeNote() {
        assertEquals("KJ7RBS Jadon", new Buddy("KJ7RBS", "Jadon", "").tooltip());
        assertEquals("<html><div style='width:300px'>KJ7RBS Jadon<br>a &lt;b&gt; &amp; c</div></html>",
                new Buddy("KJ7RBS", "Jadon", "a <b> & c").tooltip());
    }

    @Test
    void aNoteHasUpTo200Characters() {
        assertNull(Buddy.noteError("x".repeat(200)));
        assertEquals("Note is limited to 200 characters.", Buddy.noteError("x".repeat(201)));
        assertEquals("Note cannot contain |.", Buddy.noteError("a|b"));
        assertEquals("Name is limited to 40 characters.", Buddy.nameError("x".repeat(41)));
    }
}

package com.pactorratt.alpha.radio;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GridSquareTest {

    @Test
    void putsTheCaseRightAndFillsInTheMiddle() {
        assertEquals("DN22rn", GridSquare.tidy("dn22RN"));
        assertEquals("DN22rn", GridSquare.tidy(" DN22rn "));
        assertEquals("DN22mm", GridSquare.tidy("dn22"));
        assertEquals("AA00aa", GridSquare.tidy("aa00aa"));
        assertEquals("RR99xx", GridSquare.tidy("RR99XX"));
    }

    @Test
    void refusesAnythingElseAndSaysWhy() {
        for (String wrong : List.of("DN2", "DN22r", "DN22rn1", "SN22rn", "DS22", "DN22yn", "DN22ry", "22DNrn", "DN 22", "DN22rn55")) {
            assertNull(GridSquare.tidy(wrong), wrong);
            assertTrue(GridSquare.problem(wrong).startsWith(wrong + " isn't a grid square."), wrong);
        }
        for (String empty : new String[] {"", "  ", null}) {
            assertNull(GridSquare.tidy(empty));
            assertEquals("On-air reports need your grid square, such as DN22rn or DN22.", GridSquare.problem(empty));
        }
    }
}

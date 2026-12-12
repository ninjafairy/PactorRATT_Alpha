package com.pactorratt.alpha.app;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BuildInfoTest {

    @Test
    void regularBuildShowsItsVersionAsItIs() {
        assertEquals(Optional.of("0.0.116"), BuildInfo.shownForm("0.0.116", null));
        assertEquals(Optional.of("0.1.0"), BuildInfo.shownForm("0.1.0", ""));
        assertEquals(Optional.of("0.1.0"), BuildInfo.shownForm("0.1.0", "   "));
    }

    @Test
    void experimentalBuildShowsItsId() {
        assertEquals(Optional.of("ft8-test"), BuildInfo.shownForm("0.0.116", "ft8-test"));
        assertEquals(Optional.of("ft8-test"), BuildInfo.shownForm(null, " ft8-test "));
    }

    @Test
    void unpackagedRunHasNoBuild() {
        assertEquals(Optional.empty(), BuildInfo.shownForm(null, null));
        assertEquals(Optional.empty(), BuildInfo.shownForm("", ""));
    }
}

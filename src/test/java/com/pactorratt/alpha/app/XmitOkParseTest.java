package com.pactorratt.alpha.app;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class XmitOkParseTest {

    @Test
    void terseValues() {
        assertEquals(Boolean.TRUE, AppController.parseXmitOk("Y"));
        assertEquals(Boolean.FALSE, AppController.parseXmitOk("N"));
        assertEquals(Boolean.TRUE, AppController.parseXmitOk("ON"));
        assertEquals(Boolean.FALSE, AppController.parseXmitOk("OFF"));
        assertEquals(Boolean.FALSE, AppController.parseXmitOk(" n "));
    }

    @Test
    void verbosePrefix() {
        assertEquals(Boolean.TRUE, AppController.parseXmitOk("XMITOK ON"));
        assertEquals(Boolean.FALSE, AppController.parseXmitOk("xmitok off"));
        assertEquals(Boolean.FALSE, AppController.parseXmitOk("XMITOKOFF"));
    }

    @Test
    void unknownIsNull() {
        assertNull(AppController.parseXmitOk(null));
        assertNull(AppController.parseXmitOk(""));
        assertNull(AppController.parseXmitOk("   "));
        assertNull(AppController.parseXmitOk("XMITOK"));
        assertNull(AppController.parseXmitOk("?"));
    }
}

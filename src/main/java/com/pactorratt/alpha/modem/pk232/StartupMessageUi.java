package com.pactorratt.alpha.modem.pk232;

/**
 * Presents the PK-232 startup/sign-on text captured after autobaud.
 * Implementations must marshal UI onto the EDT and block until dismissed.
 */
@FunctionalInterface
interface StartupMessageUi {

    /**
     * Show message; block until OK. Called from worker thread — must use EDT invokeAndWait.
     */
    void showStartupMessage(String message) throws InterruptedException;
}

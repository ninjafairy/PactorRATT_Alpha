package com.pactorratt.alpha.modem.pk232;

/**
 * Blocking warning during TNC init (user {@code config.ini} INIT). Worker thread — EDT invokeAndWait.
 */
@FunctionalInterface
interface InitWarningUi {

    void showInitWarning(String title, String message) throws InterruptedException;
}

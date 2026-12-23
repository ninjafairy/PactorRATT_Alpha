package com.pactorratt.alpha.modem;

/** How a driver talks to the user while it connects. Called from the thread that called the driver. */
public interface ModemPrompts {

    /** Shows a message and waits until it is closed. */
    void tell(String title, String message) throws InterruptedException;

    /** The same, as a warning. */
    void warn(String title, String message) throws InterruptedException;

    /** Shows a message that closes itself after {@code seconds}. Doesn't wait. */
    void notice(String title, String message, int seconds);

    /**
     * Asks a yes or no question and waits for the answer.
     *
     * @param intro    shown first; may be empty
     * @param copyable text the user may want to copy, such as an ID to report; may be empty
     * @param question the question, with anything that belongs right above it
     * @return true only for yes
     */
    boolean confirm(String title, String intro, String copyable, String question) throws InterruptedException;
}

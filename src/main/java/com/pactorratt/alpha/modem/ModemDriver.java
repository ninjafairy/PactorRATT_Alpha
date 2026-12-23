package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.config.AppConfig;

import java.io.IOException;

/**
 * One connection to one modem. A new one is made for each connect and is not used again once closed.
 *
 * <p>Calls block, so never make them on the event thread. {@link #isOpen} is the exception.
 */
public interface ModemDriver {

    /** Why these settings can't be used to connect yet, in words for the user, or null when they can. */
    String notReady(AppConfig settings);

    /**
     * Reaches the modem, checks it, and sets it up. A question to the user comes after the check and
     * before anything on the modem is changed, so a "no" leaves it as it was.
     *
     * <p>Unless the result is connected, the connection may still be open, so its raw traffic can be
     * examined. {@link #close} ends that.
     *
     * @param listener told what the modem reports, from the end of setup until {@link #close}
     * @throws InterruptedException when the user cancelled. The connection is closed.
     */
    OpenResult open(AppConfig settings, ModemPrompts prompts, ModemListener listener)
            throws InterruptedException;

    /**
     * Asks the modem what it is doing now. The answer also goes to the listener.
     *
     * @return {@link LinkState#UNKNOWN} when it can't be made out
     */
    LinkState linkState() throws IOException, InterruptedException;

    /** True while the connection to the modem is up, set up or not. Never blocks. */
    boolean isOpen();

    /**
     * Lets the modem go and closes the connection. Does nothing when it isn't open.
     *
     * @param programExit true when PactorRATT is closing, false when it may connect again
     */
    void close(boolean programExit);
}

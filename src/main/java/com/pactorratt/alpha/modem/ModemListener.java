package com.pactorratt.alpha.modem;

/**
 * What a connected modem reports. Calls come one at a time and in order, on a thread of the driver's,
 * whether the modem sent the news itself or the driver had to ask for it. Don't block in one.
 */
public interface ModemListener {

    /**
     * Text from the other station, or heard while listening. It comes as it arrives, so a line may take
     * several calls. {@code \r}, {@code \n} or both end a line, and a backspace erases the character
     * before it.
     */
    void textReceived(String text);

    /**
     * A station was heard calling another. Not reported as text too.
     *
     * @param call who was being called, or what was heard of it; empty when that can't be read
     * @param line what the modem printed, for the transcript
     */
    void connectFrameHeard(String call, String line);

    /** A link started, whichever end called. */
    void linkUp(String peer, boolean longPath);

    /** The link ended. @param detail how, in the modem's words */
    void linkDown(String detail);

    /** An outgoing call got no answer. The modem has stopped calling. */
    void callFailed(String detail);

    /** An FEC send is over, whether it finished or was aborted. */
    void fecEnded();

    /** {@link ModemDriver#fec} has a new answer. */
    void fecChanged();

    /** The modem said something new about what it is doing. */
    void stateChanged(LinkState news);

    /** The connection to the modem failed, linked or not. It is closed. */
    void connectionLost(String message);
}

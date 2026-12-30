package com.pactorratt.alpha.modem;

import java.io.IOException;
import java.util.List;
import java.util.Set;

/**
 * One connection to one modem. {@link ModemType#driver} makes a new one for each connect, and it is not
 * used again once closed.
 *
 * <p><b>Calls block</b>, so never make them on the event thread, except {@link #isOpen}.
 *
 * <p><b>Actions</b> return once the modem has accepted them, which is before anything is on the air. Each
 * returns what it did in the modem's own words, such as the commands it sent, for the program to put in a
 * notice. One runs at a time, and later ones wait, except that {@link #abort} stops one that is
 * partway. An {@link IOException} has a message for the user.
 *
 * <p>Text may have any line ends and any characters. The driver makes it fit the modem, and leaves out
 * characters the modem would take as commands.
 */
public interface ModemDriver {

    // ---- the connection

    /**
     * Reaches the modem, checks it, and sets it up. A question to the user comes after the check and
     * before anything on the modem is changed, so a "no" leaves it as it was.
     *
     * <p>Unless the result is connected, the connection may still be open, so its raw traffic can be
     * examined. {@link #close} ends that.
     *
     * @param own      the user's callsigns. With one that {@link ModemType} has something against, it fails before anything
     *                 is sent.
     * @param options  this modem's, as they were when connecting started
     * @param listener told what the modem reports, from the end of setup until {@link #close}
     * @throws InterruptedException when the user cancelled. The connection is closed.
     */
    OpenResult open(OwnCalls own, OptionValues options, ModemPrompts prompts, ModemListener listener)
            throws InterruptedException;

    /** True while the connection to the modem is up, set up or not. Never blocks. */
    boolean isOpen();

    /**
     * Lets the modem go and closes the connection. Ends a call, a link or an FEC send first. Does nothing when it isn't
     * open.
     *
     * @param programExit true when PactorRATT is closing, false when it may connect again
     */
    void close(boolean programExit);

    /**
     * Asks the modem what it is doing now. The answer also goes to the listener.
     *
     * @return {@link LinkState#UNKNOWN} when it can't be made out
     */
    LinkState linkState() throws IOException, InterruptedException;

    // ---- listening

    /**
     * {@link Feature#LISTEN}. Turns listening for other stations on or off. The driver keeps the modem that way: during a call, a
     * link or an FEC send it only takes note, and sees to it when that ends.
     *
     * @throws IOException also when the modem is in a mode it can't listen from. Listening is then off.
     */
    void setListen(boolean on) throws IOException, InterruptedException;

    // ---- a call

    /**
     * Starts calling. {@link ModemListener#linkUp} or {@link ModemListener#callFailed} follows.
     *
     * @param longPath only with {@link Feature#LONG_PATH}
     * @throws StillSending when it failed and the modem may be calling all the same, so that the user can still cancel
     */
    void call(String callsign, boolean longPath) throws IOException, InterruptedException;

    String cancelCall() throws IOException, InterruptedException;

    // ---- a link

    String sendText(String text) throws IOException, InterruptedException;

    /** Sends the text, which may be empty, and disconnects once everything has been sent. */
    String sendThenDisconnect(String text) throws IOException, InterruptedException;

    /** Sends the text, which may be empty, and hands the link over once everything has been sent. */
    String sendThenChangeover(String text) throws IOException, InterruptedException;

    /**
     * Drops what hasn't been sent and disconnects, whichever end is sending.
     *
     * @param farewell sent first; may be empty
     */
    String disconnectNow(String farewell) throws IOException, InterruptedException;

    /** Drops what hasn't been sent and hands the link over. */
    String changeoverNow() throws IOException, InterruptedException;

    /** {@link Feature#SEIZE}. Takes the link while the other end is sending. */
    String seize() throws IOException, InterruptedException;

    // ---- FEC

    /**
     * Those of {@link ModemType#features} that this modem turned out not to have, once connected. The program then
     * hides them. Never blocks.
     */
    default Set<Feature> missing() {
        return Set.of();
    }

    /** How this modem can send FEC, once connected. {@link ModemListener#fecChanged} says when that changes. Never blocks. */
    FecAbility fec();

    /** What this modem puts on the air as it is set now, for on-air reports. Only asked once connected. Never blocks. */
    OnAirSignal onAir();

    /** A call or an FEC send failed, and the modem couldn't be stopped. The event for its end follows once it has. */
    final class StillSending extends IOException {
        public StillSending(String message) {
            super(message);
        }
    }

    /**
     * Sends text to anyone listening. {@link ModemListener#fecEnded} follows when it is over. When it fails, the driver
     * stops the modem first.
     *
     * @param how one that {@link #fec} offers
     * @throws StillSending when it failed and the modem may still be sending, so that the user can still abort
     */
    String sendFec(String text, Fec how) throws IOException, InterruptedException;

    // ---- getting out

    enum AbortWhat { LINK, FEC }

    /** Told how an abort is going, on the thread that called {@link #abort}. */
    interface AbortProgress {
        /** The modem was told to stop. Whether it did isn't known yet. */
        void attempted();

        /** It didn't, or didn't answer, and is told again. */
        void retrying();
    }

    /**
     * Forces a link or an FEC send down, without waiting for the other station or for unsent text. Keeps
     * trying for a while.
     *
     * @return false when it is still up after every try
     */
    boolean abort(AbortWhat what, AbortProgress progress) throws InterruptedException;

    // ---- only with the feature

    /** {@link Feature#XMIT_INHIBIT}. False too when the modem's answer can't be made out. */
    boolean transmitInhibited() throws IOException, InterruptedException;

    /** {@link Feature#XMIT_INHIBIT}. Checks that it took. */
    void setTransmitInhibit(boolean on) throws IOException, InterruptedException;

    /** {@link Feature#MAILBOX}. Null when the modem's answer can't be made out. */
    Boolean mailboxOn() throws IOException, InterruptedException;

    /** {@link Feature#MAILBOX}. Checks that it took. */
    void turnMailboxOff() throws IOException, InterruptedException;

    // ---- the modem's own settings

    /**
     * Changes one of {@link ModemType#parameters} on the connected modem, if that can be done now.
     *
     * @param value null to go back to what the modem itself has
     * @return false when it counts from the next connect only: something is on the air, or the modem takes this one
     *         only then
     */
    default boolean setParameter(String key, String value) throws IOException, InterruptedException {
        return false;
    }

    // ---- commands the user writes

    /**
     * Runs a macro line that is a command for the modem, and waits until the modem has accepted it.
     *
     * @param command the line without the backslash it starts with
     */
    default void macroCommand(String command) throws IOException, InterruptedException {
        throw new IOException("this modem takes no commands from macros.");
    }

    /**
     * Sends a command typed in the Debug Monitor, and doesn't wait for an answer. Works whenever the
     * connection is open, set up or not.
     *
     * @param typed what is in each of {@link ModemType#commandBoxes}
     */
    default void sendTyped(List<String> typed) throws IOException, InterruptedException {
        throw new IOException("This modem takes no typed commands.");
    }
}

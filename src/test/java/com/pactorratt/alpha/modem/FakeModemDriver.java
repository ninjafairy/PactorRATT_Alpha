package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.config.AppConfig;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

/**
 * An invented modem, as unlike the PK-232 as the API allows: it has no COM port and no Host Mode. If the
 * program can't work with it, something about the PK-232 was left in the program.
 */
final class FakeModemDriver implements ModemDriver {

    static final String ID = "fake";

    /** What the program asked of every fake modem since the test made this list. */
    final List<String> calls;
    /** Open waits for this, so a test can cancel it. */
    final CountDownLatch answers;
    private volatile boolean open;
    /** The modem that is open, for a test to speak through. */
    static volatile ModemListener listener;
    static volatile LinkState state = LinkState.UNKNOWN;

    private FakeModemDriver(List<String> calls, CountDownLatch answers) {
        this.calls = calls;
        this.answers = answers;
        calls.add("made");
    }

    /** A program with only fake modems. */
    static ModemDrivers only(List<String> calls, CountDownLatch answers) {
        return new ModemDrivers(
                List.of(new ModemDrivers.Modem(ID, "Fake", context -> new FakeModemDriver(calls, answers))),
                () -> {
                    throw new AssertionError("The fake modem has no COM port");
                });
    }

    static List<String> calls() {
        return new CopyOnWriteArrayList<>();
    }

    @Override
    public Set<Feature> features() {
        return Set.of();
    }

    @Override
    public List<FecMode> fecModes() {
        return List.of(new FecMode("Only", "the one way", true));
    }

    @Override
    public int noAnswerSeconds() {
        return 30;
    }

    @Override
    public void setListen(boolean on) {
        calls.add("listen " + on);
    }

    @Override
    public void call(String callsign, boolean longPath) {
        calls.add("call " + callsign + (longPath ? " long path" : ""));
    }

    @Override
    public String cancelCall() {
        return did("cancel call");
    }

    @Override
    public String sendText(String text) {
        return did("text " + text);
    }

    @Override
    public String sendThenDisconnect(String text) {
        return did("text " + text + ", disconnect");
    }

    @Override
    public String sendThenChangeover(String text) {
        return did("text " + text + ", changeover");
    }

    @Override
    public String disconnectNow(String farewell) {
        return did("disconnect now " + farewell);
    }

    @Override
    public String changeoverNow() {
        return did("changeover now");
    }

    @Override
    public String seize() {
        return did("seize");
    }

    @Override
    public String sendFec(String text, FecMode mode) {
        return did("fec " + mode.name() + " " + text);
    }

    @Override
    public boolean abort(AbortWhat what, AbortProgress progress) {
        calls.add("abort " + what);
        return true;
    }

    private String did(String what) {
        calls.add(what);
        return "FAKE:" + what;
    }

    // Nothing may ask for these, because the fake modem doesn't have the features.

    @Override
    public boolean transmitInhibited() {
        throw new AssertionError("no transmit inhibit");
    }

    @Override
    public void setTransmitInhibit(boolean on) {
        throw new AssertionError("no transmit inhibit");
    }

    @Override
    public Boolean mailboxOn() {
        throw new AssertionError("no mailbox");
    }

    @Override
    public void turnMailboxOff() {
        throw new AssertionError("no mailbox");
    }

    @Override
    public String notReady(AppConfig settings) {
        return null;
    }

    @Override
    public OpenResult open(AppConfig settings, ModemPrompts prompts, ModemListener listener)
            throws InterruptedException {
        calls.add("open");
        FakeModemDriver.listener = listener;
        answers.await();
        open = true;
        return OpenResult.connected("Fake 1.0", settings.getCallsign());
    }

    @Override
    public LinkState linkState() {
        calls.add("state?");
        listener.stateChanged(state);
        return state;
    }

    @Override
    public boolean isOpen() {
        return open;
    }

    @Override
    public void close(boolean programExit) {
        if (open) {
            open = false;
            calls.add(programExit ? "close for exit" : "close");
        }
    }
}

package com.pactorratt.alpha.modem;

import javax.swing.JFrame;
import java.io.IOException;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

/**
 * An invented modem, as unlike the PK-232 as the API allows: it has no COM port and no Host Mode. If the
 * program can't work with it, something about the PK-232 was left in the program.
 */
public final class FakeModem implements ModemType {

    public static final ModemOption<String> ADDRESS =
            ModemOption.text("address", "Network address", "").askedWhenMissing().ofConnection();
    public static final ModemOption<Boolean> LOUD = ModemOption.onOff("loud", "Sound", "Loud", false);
    /** The modem keeps it until the user sets one. */
    public static final ModemOption<Integer> VOLUME = ModemOption.leftToModem("volume", "Volume");

    private final String id;
    private final Set<Feature> features;
    /** What is known before connecting. */
    private final FecAbility fec;
    private final List<ModemTool> tools;

    /** What the program asked of every connection since the test made this. */
    final List<String> calls = new CopyOnWriteArrayList<>();
    /** What the connected one can do. */
    volatile FecAbility connectedFec;
    /** What the connected one puts on the air. */
    volatile OnAirSignal onAir = new OnAirSignal(1500, 3);
    /** What the connected one turns out not to have. */
    volatile Set<Feature> missing = Set.of();
    volatile boolean tested = true;
    /** Open waits for this, so a test can cancel it. */
    final CountDownLatch answers = new CountDownLatch(1);
    /** Until this is over, it puts its settings back, when it is closed and when a connect is cancelled. Null for at once. */
    volatile CountDownLatch cleaning;
    /** It connects although the connect was cancelled, as when the answer had come already. */
    volatile boolean connectsAnyway;
    /** What the connected one is told through. */
    volatile ModemListener listener;
    volatile int noAnswerSeconds = 30;
    volatile int signOffSeconds;
    volatile LinkState state = LinkState.UNKNOWN;
    volatile OptionValues openedWith;
    /** What it has for {@link #VOLUME}, as if it had been connected. */
    volatile Integer ownVolume;
    /** What it does with the user's other callsign. Null for one that only has one for Pactor. */
    volatile String callsignUse;
    /** What it takes as callsigns, for both. */
    volatile String callsignRule = ".*";
    /** The callsigns it was opened with. */
    volatile OwnCalls own;
    /** False for one that stays on the air whatever it is told. */
    volatile boolean abortWorks = true;
    /** Why these fail, or null when they don't. */
    volatile IOException callFails;
    volatile IOException cancelFails;
    volatile IOException fecFails;

    private FakeModem(String id, Set<Feature> features, FecAbility fec, List<ModemTool> tools) {
        this.id = id;
        this.features = features;
        this.fec = fec;
        this.connectedFec = fec;
        this.tools = tools;
    }

    /** Can do what every button needs, but has no mailbox and no transmit inhibit. */
    public static FakeModem able(String id) {
        return new FakeModem(id, EnumSet.of(Feature.LISTEN, Feature.LONG_PATH, Feature.SEIZE, Feature.CONNECT_FRAMES),
                new FecAbility(List.of(new FecMode("Only", "the one way", true, Fec.pactor1(100, 2))), List.of()),
                List.of(new ModemTool("Fake tool…", true, host -> new JFrame("Fake tool"))));
    }

    /** Only calls and answers calls. */
    public static FakeModem bare(String id) {
        return new FakeModem(id, Set.of(), FecAbility.NONE, List.of());
    }

    /** A program with only these. */
    public static ModemDrivers only(ModemType... modems) {
        return new ModemDrivers(List.of(modems), () -> {
            throw new AssertionError("A fake modem has no COM port");
        });
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String name() {
        return "Fake " + id;
    }

    @Override
    public boolean tested() {
        return tested;
    }

    @Override
    public List<ModemOption<?>> options() {
        return List.of(ADDRESS, LOUD, VOLUME);
    }

    @Override
    public Object modemsOwn(ModemOption<?> option) {
        return option == VOLUME ? ownVolume : null;
    }

    @Override
    public String notReady(OptionValues options) {
        return null;
    }

    @Override
    public String callsignUse() {
        return callsignUse;
    }

    @Override
    public String callsignProblem(String callsign) {
        return callsign.matches(callsignRule) ? null : "Fake " + id + " doesn't take it.";
    }

    @Override
    public String pactorCallsignProblem(String callsign) {
        return callsignProblem(callsign);
    }

    @Override
    public Set<Feature> features() {
        return features;
    }

    @Override
    public FecAbility fec() {
        return fec;
    }

    @Override
    public int noAnswerSeconds() {
        return noAnswerSeconds;
    }

    @Override
    public int signOffSeconds() {
        return signOffSeconds;
    }

    @Override
    public String how(ModemAction action) {
        return "";
    }

    @Override
    public StartupWarning startupWarning() {
        return new StartupWarning("", "");
    }

    @Override
    public String macroHelp() {
        return "";
    }

    @Override
    public List<ModemTool> tools() {
        return tools;
    }

    @Override
    public TrafficReader trafficReader() {
        return new TrafficReader() {
            @Override
            public List<byte[]> read(boolean transmit, byte[] bytes) {
                return List.of(bytes);
            }

            @Override
            public List<byte[]> quiet() {
                return List.of();
            }
        };
    }

    @Override
    public List<CommandBox> commandBoxes() {
        return List.of();
    }

    @Override
    public ModemDriver driver(DriverContext context) {
        calls.add("made");
        return new Driver();
    }

    private final class Driver implements ModemDriver {

        private volatile boolean open;

        @Override
        public OpenResult open(OwnCalls own, OptionValues options, ModemPrompts prompts, ModemListener listener)
                throws InterruptedException {
            calls.add("open");
            FakeModem.this.own = own;
            openedWith = options;
            FakeModem.this.listener = listener;
            try {
                answers.await();
            } catch (InterruptedException e) {
                if (!connectsAnyway) {
                    cleanUp();
                    throw e;
                }
                uninterrupted(answers);
            }
            open = true;
            return OpenResult.connected("Fake 1.0", own.pactor());
        }

        @Override
        public boolean isOpen() {
            return open;
        }

        private void cleanUp() {
            CountDownLatch until = cleaning;
            if (until != null) {
                calls.add("cleaning");
                uninterrupted(until);
                calls.add("clean");
            }
        }

        private static void uninterrupted(CountDownLatch until) {
            boolean interrupted = false;
            while (true) {
                try {
                    until.await();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void close(boolean programExit) {
            if (open) {
                cleanUp();
                open = false;
                calls.add(programExit ? "close for exit" : "close");
            }
        }

        @Override
        public LinkState linkState() {
            calls.add("state?");
            listener.stateChanged(state);
            return state;
        }

        @Override
        public void setListen(boolean on) {
            needs(Feature.LISTEN);
            calls.add("listen " + on);
        }

        @Override
        public void call(String callsign, boolean longPath) throws IOException {
            if (longPath) {
                needs(Feature.LONG_PATH);
            }
            calls.add("call " + callsign + (longPath ? " long path" : ""));
            if (callFails != null) {
                throw callFails;
            }
        }

        @Override
        public String cancelCall() throws IOException {
            calls.add("cancel call");
            if (cancelFails != null) {
                throw cancelFails;
            }
            return "FAKE:cancel call";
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
            needs(Feature.SEIZE);
            return did("seize");
        }

        @Override
        public FecAbility fec() {
            return connectedFec;
        }

        @Override
        public OnAirSignal onAir() {
            return onAir;
        }

        @Override
        public Set<Feature> missing() {
            return missing;
        }

        @Override
        public String sendFec(String text, Fec how) throws IOException {
            if (!connectedFec.allows(how)) {
                throw new AssertionError("can't send " + how);
            }
            calls.add("fec " + how.saved() + " " + text);
            if (fecFails != null) {
                throw fecFails;
            }
            return "FAKE:fec";
        }

        @Override
        public boolean abort(AbortWhat what, AbortProgress progress) {
            calls.add("abort " + what);
            return abortWorks;
        }

        @Override
        public boolean transmitInhibited() {
            needs(Feature.XMIT_INHIBIT);
            return false;
        }

        @Override
        public void setTransmitInhibit(boolean on) {
            needs(Feature.XMIT_INHIBIT);
        }

        @Override
        public Boolean mailboxOn() {
            needs(Feature.MAILBOX);
            return false;
        }

        @Override
        public void turnMailboxOff() {
            needs(Feature.MAILBOX);
        }

        private String did(String what) {
            calls.add(what);
            return "FAKE:" + what;
        }

        /** The program may not ask for what the modem doesn't have. */
        private void needs(Feature feature) {
            if (!features.contains(feature)) {
                calls.add("ASKED FOR " + feature);
                throw new AssertionError("no " + feature);
            }
        }
    }
}

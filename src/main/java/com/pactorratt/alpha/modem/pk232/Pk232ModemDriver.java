package com.pactorratt.alpha.modem.pk232;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.hostmode.CompatResult;
import com.pactorratt.alpha.hostmode.HostSession;
import com.pactorratt.alpha.hostmode.OpmodeParser;
import com.pactorratt.alpha.hostmode.TncInitializer;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemListener;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.util.Locale;
import java.util.function.Consumer;

/** The AEA PK-232 family in Host Mode, over a COM port. */
public final class Pk232ModemDriver implements ModemDriver {

    private static final long COMMAND_TIMEOUT_MS = 2000;
    private static final int FIRMWARE_NOTICE_SECONDS = 4;
    private static final int IN_TESTING_NOTICE_SECONDS = 5;

    private final DebugLog debugLog;
    private final TncInitializer initializer;

    private final Consumer<String> monitorNote;

    private volatile HostSession session;
    /** Set once connected. */
    private volatile Pk232Link link;
    /** Set for the length of {@link #open}. */
    private volatile AppConfig settings;
    private volatile ModemPrompts prompts;

    public Pk232ModemDriver(DriverContext context) {
        debugLog = context.debugLog();
        monitorNote = context.monitorNote();
        initializer = new TncInitializer(debugLog, context.comPorts(), context.traffic(),
                signOn -> {
                    if (settings.isDisplayStartup()) {
                        prompts.tell("PK-232 Startup Message", signOn);
                    }
                },
                firmware -> {
                    if (settings.isDisplayStartup()) {
                        prompts.notice("TNC Firmware / Hardware", firmware, FIRMWARE_NOTICE_SECONDS);
                    }
                },
                inTesting -> prompts.notice("TNC compatibility",
                        inTesting + CompatResult.NOTIFY_BUGS_SUFFIX, IN_TESTING_NOTICE_SECONDS),
                (title, message) -> prompts.warn(title, message),
                context.configDir());
    }

    @Override
    public String notReady(AppConfig settings) {
        return settings.getComPort() == null || settings.getComPort().isBlank()
                ? "Select a COM port under Settings → COM Port before connecting."
                : null;
    }

    @Override
    public OpenResult open(AppConfig settings, ModemPrompts prompts, ModemListener listener)
            throws InterruptedException {
        this.settings = settings;
        this.prompts = prompts;
        try {
            TncInitializer.InitResult result = initializer.connect(settings);
            session = result.session;
            if (result.outcome == TncInitializer.Outcome.WARN_NEEDS_CONFIRM) {
                if (!confirmUnknownTnc(result.compat)) {
                    return OpenResult.cancelled();
                }
                result = initializer.continueAfterWarn(session, settings, result.compat);
            }
            return switch (result.outcome) {
                case SUCCESS -> connected(result.firmwareLabel, listener);
                case HARD_REFUSE -> OpenResult.refused(result.message);
                default -> OpenResult.failed(result.message);
            };
        } catch (InterruptedException e) {
            close(false);
            throw e;
        }
    }

    private OpenResult connected(String firmware, ModemListener listener) throws InterruptedException {
        HostSession connected = session;
        link = new Pk232Link(listener, this::linkState, debugLog, monitorNote);
        connected.addListener(link::hostEvent);
        String callsign = readCallsign(connected);
        return connected.isOpen()
                ? OpenResult.connected(firmware, callsign)
                : OpenResult.failed("The COM port was lost during setup.");
    }

    private boolean confirmUnknownTnc(CompatResult compat) throws InterruptedException {
        String fingerprint = compat.hexFingerprint();
        String label = compat.label();
        String intro = label.isBlank() || label.equalsIgnoreCase("unknown")
                ? ""
                : label + " (fingerprint " + fingerprint + ").";
        return prompts.confirm("TNC compatibility warning", intro, "Unknown TNC fingerprint " + fingerprint,
                "You may continue at your own risk.\n"
                        + "Please email the fingerprint to " + AppConfig.SUPPORT_EMAIL + ".\n"
                        + "Continue connecting?");
    }

    /** {@code ML} query. Empty when it can't be read, which doesn't stop the connect. */
    private String readCallsign(HostSession from) throws InterruptedException {
        try {
            String value = from.sendCommand("ML", COMMAND_TIMEOUT_MS).text();
            if (value.toLowerCase(Locale.ROOT).startsWith("mycall")) {
                value = value.substring("mycall".length()).trim();
            }
            debugLog.info("ML query: " + (value.isEmpty() ? "(empty)" : value));
            return value;
        } catch (IOException e) {
            debugLog.info("ML query failed: " + (e.getMessage() == null ? "failed" : e.getMessage()));
            return "";
        }
    }

    /** {@code OP} query. Its reply is the state itself, not an OK. */
    @Override
    public LinkState linkState() throws IOException, InterruptedException {
        HostSession open = session;
        if (open == null) {
            throw new IOException("TNC not connected.");
        }
        return Pk232Link.state(OpmodeParser.decode(open.sendCommand("OP", COMMAND_TIMEOUT_MS).frame));
    }

    @Override
    public boolean isOpen() {
        HostSession open = session;
        return open != null && open.isOpen();
    }

    @Override
    public void close(boolean programExit) {
        Pk232Link stopping = link;
        link = null;
        if (stopping != null) {
            stopping.stop();
        }
        HostSession closing = session;
        session = null;
        initializer.abort(closing, programExit);
    }

    /**
     * The open Host Mode session, or null. Lent to {@code AppController} for what hasn't moved into
     * this driver yet, and to be removed once everything has.
     */
    public HostSession session() {
        return session;
    }
}

package com.pactorratt.alpha.modem.pk900;

import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.PortSettings;
import com.pactorratt.alpha.serial.SerialByteListener;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Opens the serial port, enters Host Mode, runs compatibility checks, and sets the TNC up.
 * Does not show disposition dialogs; {@link com.pactorratt.alpha.app.AppController} presents
 * compat fingerprint info, startup text, and warn/refuse dialogs on the EDT.
 */
final class TncInitializer {

    private static final long PROBE_TIMEOUT_MS = 250;
    private static final long COMMAND_TIMEOUT_MS = 250;
    private static final long LEAVE_HOST_TIMEOUT_MS = 2000;
    private static final long ASCII_SETTLE_MS = 300;
    private static final long RESTART_SETTLE_MS = 500;
    private static final long STARTUP_QUIET_MS = 500;
    private static final long STARTUP_MAX_WAIT_MS = 15000;

    public enum Outcome {
        SUCCESS,
        HARD_REFUSE,
        WARN_NEEDS_CONFIRM,
        FAILED,
        CANCELLED
    }

    /**
     * @param own            the user's callsigns. The TNC keeps its own for one that is empty.
     * @param enableTransmit clear XMIT Inhibit
     * @param onlySettings   read the TNC's own settings and change nothing
     */
    public record Setup(PortSettings port, OwnCalls own, int wrapColumns, boolean enableTransmit,
                        boolean onlySettings) {
    }

    public static final class InitResult {
        public final Outcome outcome;
        public final CompatResult compat;
        public final String message;
        public final HostSession session;
        public final String firmwareLabel;

        public InitResult(Outcome outcome, CompatResult compat, String message,
                          HostSession session, String firmwareLabel) {
            this.outcome = outcome;
            this.compat = compat;
            this.message = message == null ? "" : message;
            this.session = session;
            this.firmwareLabel = firmwareLabel;
        }
    }

    private final DebugLog debugLog;
    private final Supplier<ByteLink> links;
    private final SerialByteListener serialTap;
    private final StartupMessageUi startupUi;
    private final CompatInfoUi compatInfoUi;
    private final CompatNotifyUi compatNotifyUi;
    private final InitWarningUi initWarningUi;
    private final Path configDir;
    private final InitFile initFile;
    private volatile TncSettings settings;

    /** @param links makes the unopened link each connect uses */
    public TncInitializer(DebugLog debugLog, Supplier<ByteLink> links, SerialByteListener serialTap,
                          StartupMessageUi startupUi, CompatInfoUi compatInfoUi,
                          CompatNotifyUi compatNotifyUi, InitWarningUi initWarningUi,
                          Path configDir) {
        this.debugLog = Objects.requireNonNull(debugLog);
        this.links = Objects.requireNonNull(links);
        this.serialTap = serialTap;
        this.startupUi = startupUi;
        this.compatInfoUi = compatInfoUi;
        this.compatNotifyUi = compatNotifyUi;
        this.initWarningUi = initWarningUi;
        this.configDir = Objects.requireNonNull(configDir, "configDir");
        initFile = new InitFile(configDir);
    }

    /**
     * Open port, enter Host Mode, and run compatibility check. On warn, returns with session
     * still open; on success runs coded init.
     */
    public InitResult connect(Setup config) throws InterruptedException {
        Objects.requireNonNull(config, "config");
        HostSession session = null;
        try {
            session = new HostSession(debugLog, links.get());
            if (serialTap != null) {
                session.addSerialByteListener(serialTap);
            }
            session.open(config.port());
            checkInterrupted();
            runAutobaudKick(session);

            if (!enterHostMode(session)) {
                // Leave session open — AppController may retain it for Debug Monitor.
                return failed(session, "Could not enter Host Mode.");
            }

            CompatResult compat = readCompat(session);
            switch (compat.disposition()) {
                case HARD_REFUSE -> {
                    return new InitResult(
                            Outcome.HARD_REFUSE, compat, compat.message(), session, compat.label());
                }
                case WARN_CONTINUE -> {
                    return new InitResult(
                            Outcome.WARN_NEEDS_CONFIRM,
                            compat,
                            compat.message(),
                            session,
                            compat.label());
                }
                case SUPPORTED -> {
                    return setUp(session, config, compat);
                }
                case NOTIFY -> {
                    if (compatNotifyUi != null) {
                        compatNotifyUi.showInTestingNotify(compat.label());
                    }
                    return setUp(session, config, compat);
                }
                default -> throw new IllegalStateException("Unexpected disposition: " + compat.disposition());
            }
        } catch (IOException e) {
            debugLog.info("TNC connect failed: " + e.getMessage());
            // Leave session open if port came up — AppController decides retain vs close.
            return failed(session, e.getMessage());
        } catch (InterruptedException e) {
            // The caller never receives this session on interrupt, so it cannot retain or close it.
            if (settings != null) {
                abort(session);
            } else if (session != null && session.isOpen()) {
                session.close();
            }
            throw e;
        }
    }

    /**
     * After the user confirms a compatibility warning, run coded init on the existing session.
     */
    public InitResult continueAfterWarn(HostSession session, Setup config, CompatResult compat)
            throws InterruptedException {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(compat, "compat");
        if (!session.isOpen()) {
            return failed(compat, null, "Host session is not open.");
        }
        try {
            return setUp(session, config, compat);
        } catch (IOException e) {
            debugLog.info("TNC init after warn failed: " + e.getMessage());
            return failed(compat, session, e.getMessage());
        } catch (InterruptedException e) {
            throw e;
        }
    }

    /** The TNC's own settings, once they were read, or null. */
    TncSettings settings() {
        return settings;
    }

    /**
     * Close the session if still open (user cancel, error cleanup, or app exit). Gives the TNC its own settings back and
     * leaves Host first.
     */
    public void abort(HostSession session) {
        if (session == null) {
            return;
        }
        try {
            putSettingsBack(session);
            session.leaveHostMode(LEAVE_HOST_TIMEOUT_MS);
        } finally {
            if (session.isOpen()) {
                session.close();
            }
        }
    }

    private void putSettingsBack(HostSession session) {
        TncSettings changed = settings;
        settings = null;
        if (changed == null || !session.isOpen()) {
            return;
        }
        // Set aside, so that this isn't cut short too.
        boolean interrupted = Thread.interrupted();
        try {
            changed.putBack();
        } catch (IOException e) {
            debugLog.info("The TNC's settings weren't all put back; the next connect will: "
                    + Pk900ModemDriver.reason(e));
        } catch (InterruptedException e) {
            interrupted = true;
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private boolean enterHostMode(HostSession session) throws IOException, InterruptedException {
        if (session.probeOgg(PROBE_TIMEOUT_MS)) {
            return true;
        }
        if (session.probeOggResync(PROBE_TIMEOUT_MS)) {
            return true;
        }

        session.setState(TncState.COMMAND_MODE);
        sendAsciiWithSettle(session, "AWLEN 8");
        sendAsciiWithSettle(session, "PARITY 0");
        sendAsciiWithSettle(session, "8BITCONV ON");
        sendAsciiWithSettle(session, "RESTART");
        sleepMs(RESTART_SETTLE_MS);
        runAutobaudKick(session);
        sendAsciiWithSettle(session, "HOST ON");
        sleepMs(ASCII_SETTLE_MS);

        if (session.probeOgg(COMMAND_TIMEOUT_MS)) {
            return true;
        }
        return session.probeOggResync(COMMAND_TIMEOUT_MS);
    }

    private CompatResult readCompat(HostSession session) throws IOException, InterruptedException {
        // HPOLL stays at TNC default during compat; AE/MM are solicited host commands, not GG polls.
        // HPOLL OFF is set after compat succeeds.
        byte[] fingerprint = session.readMemory(0x0006, 4, COMMAND_TIMEOUT_MS);
        CompatResult compat = CompatChecker.evaluate(fingerprint);
        debugLog.info("Compat check: " + compat);
        if (compatInfoUi != null) {
            compatInfoUi.showCompatInfo(compat.compatInfoMessage());
        }
        return compat;
    }

    /**
     * Reads the TNC's own settings and saves them, then sets what the program needs and what the user wants instead.
     * {@link #abort} gives the TNC its own back.
     */
    private InitResult setUp(HostSession session, Setup config, CompatResult compat)
            throws IOException, InterruptedException {
        // First: the manual has another modem for Pactor than for packet, so MODEM may not say the same before.
        boolean pactor = session.sendCommand("Pt", COMMAND_TIMEOUT_MS).ok();
        TncSettings found = new TncSettings(session, debugLog, configDir);
        if (!pactor || !found.read()) {
            // Two versions of March 1993 have the same date, and one of them ("N") came without Pactor.
            return new InitResult(Outcome.HARD_REFUSE, compat, "This modem's firmware (" + compat.hexFingerprint()
                    + ") has no Pactor commands, so PactorRATT can't use it.\n"
                    + "Some firmware of 1993 was made without Pactor, with an N after the date in its startup text.",
                    session, compat.label());
        }
        settings = found;
        String tnc = compat.label() + " (" + compat.hexFingerprint() + ")"
                + (found.own().getOrDefault(Setting.CALLSIGN, "").isEmpty() ? "" : ", " + found.own().get(Setting.CALLSIGN));
        if (config.onlySettings()) {
            found.putBackLeftovers();
            return new InitResult(Outcome.SUCCESS, compat, tnc, session, compat.label());
        }
        found.backUp(tnc);
        found.putBackLeftovers();
        setCallsigns(found, config.own());

        List<String> problems = new ArrayList<>();
        initFile.ensure();
        Map<String, String> init = initFile.read(problems);
        init.keySet().stream().filter(key -> !found.has(key)).forEach(key ->
                problems.add(key + " = " + init.get(key) + ": this modem's firmware doesn't have it."));
        Map<String, String> needed = needed(config);
        Map<String, String> wanted = new LinkedHashMap<>(Parameters.usual());
        wanted.putAll(needed);
        wanted.putAll(init);
        found.use(wanted).forEach((key, has) -> {
            String problem = key + " = " + wanted.get(key) + ": the modem didn't take it, and has " + has + ".";
            if (needed.containsKey(key) || init.containsKey(key)) {
                problems.add(problem);
            } else {
                // Neither the user's wish nor needed. Nothing the user could do about it.
                debugLog.info(problem);
            }
        });
        if (config.enableTransmit()) {
            // XMITOK ON. Before the user's commands, so an XO line there still wins.
            sendRequiredCommand(session, "XOY");
            debugLog.info("Coded init XOY (XMIT enable on launch)");
        }
        if (!problems.isEmpty()) {
            warnInit("Modem settings not used", "The modem keeps its own settings for these. Those you wrote are in\n"
                    + initFile.file() + ".\n\n" + String.join("\n", problems));
        }
        runUserCommands(session);
        debugLog.info("TNC setup completed");
        return new InitResult(Outcome.SUCCESS, compat, compat.message(), session, compat.label());
    }

    /** What the rest of the driver counts on. */
    private static Map<String, String> needed(Setup config) {
        Map<String, String> needed = new LinkedHashMap<>(Parameters.NEEDED);
        needed.put(Setting.WRAP, String.valueOf(config.wrapColumns()));
        return needed;
    }

    /**
     * The user's callsigns. The TNC keeps both, so it also has them when another program or a terminal uses it. For Pactor it
     * only looks at {@code MYCALL} when {@code MYPTCALL} is empty.
     */
    private void setCallsigns(TncSettings found, OwnCalls own) throws IOException, InterruptedException {
        String packet = Calls.asShown(own.callsign());
        if (!packet.isEmpty() && !found.keep(Setting.CALLSIGN, packet)) {
            warnInit("Callsign not set", "The modem didn't take " + own.callsign() + " as its MYCALL, and has "
                    + found.now().get(Setting.CALLSIGN) + ".\n"
                    + "Pactor doesn't need it, so PactorRATT goes on.\n\n"
                    + "MYCALL can't be the same as MYMAIL or MYGATE. Give it another SSID under Settings → Program,\n"
                    + "or leave Callsign empty there.");
        }
        if (!own.pactor().isEmpty() && !found.keep(Setting.PACTOR_CALLSIGN, own.pactor())) {
            String has = found.now().getOrDefault(Setting.PACTOR_CALLSIGN, "");
            warnInit("Pactor Callsign not set", "The modem didn't take " + own.pactor() + " as its MYPTCALL, and has "
                    + (has.isEmpty() ? "none. It uses MYCALL, " + found.now().get(Setting.CALLSIGN) + "," : has + ". It uses that")
                    + " in Pactor.\n\n"
                    + "Don't transmit with a callsign that isn't yours. Change Pactor Callsign under Settings → Program,\n"
                    + "then connect again.");
        }
    }

    /**
     * The user's own Host commands, after everything else. Banned {@code OP}/{@code MM}/{@code AE}: skip + warn. Extra
     * spaces: collapse + warn. Bad ACK: warn (via thrown failure) and abort Connect.
     */
    private void runUserCommands(HostSession session) throws IOException, InterruptedException {
        for (HostCommandIni.InitLine line : initFile.commands()) {
            checkInterrupted();
            if (line.invalid()) {
                warnInit("Command skipped", line.invalidReason() + "\nLine: " + line.original());
                continue;
            }
            if (line.banned()) {
                warnInit("Command skipped", line.mnemonic() + " can't be used in " + InitFile.FILE_NAME
                        + " (OP, MM, and AE are not simple ACK commands).\nLine: " + line.original());
                debugLog.info("Skipped banned " + line.mnemonic() + ": " + line.original());
                continue;
            }
            if (line.extraSpaces()) {
                warnInit("Extra spaces", "Extra spaces were removed.\nLine: " + line.original()
                        + "\nSent as: " + line.wire());
                debugLog.info("Extra spaces: \"" + line.original() + "\" → " + line.wire());
            }
            settings.suspect(line.wire());
            HostSession.CommandResponse response = session.sendCommand(line.wire(), COMMAND_TIMEOUT_MS);
            if (!response.ok()) {
                throw new IOException("Your command failed: " + line.wire()
                        + "\nLine: " + line.original() + "\nIn: " + initFile.file()
                        + "\nHost ACK status: 0x" + Integer.toHexString(response.statusCode));
            }
            debugLog.info("User command sent " + line.wire());
        }
    }

    private void warnInit(String title, String message) throws InterruptedException {
        debugLog.info(title + ": " + message.replace('\n', ' '));
        if (initWarningUi != null) {
            initWarningUi.showInitWarning(title, message);
        }
    }

    private void sendRequiredCommand(HostSession session, String mnemonicAndArgs)
            throws IOException, InterruptedException {
        checkInterrupted();
        HostSession.CommandResponse response = session.sendCommand(mnemonicAndArgs, COMMAND_TIMEOUT_MS);
        if (!response.ok()) {
            throw new IOException("Host command failed: " + mnemonicAndArgs
                    + " (status=0x" + Integer.toHexString(response.statusCode) + ")");
        }
    }

    private void sendAsciiWithSettle(HostSession session, String line)
            throws IOException, InterruptedException {
        checkInterrupted();
        session.sendAsciiLine(line);
        sleepMs(ASCII_SETTLE_MS);
    }

    private void runAutobaudKick(HostSession session) throws IOException, InterruptedException {
        checkInterrupted();
        session.drainInbound();
        session.sendAutobaudAsterisk();
        String startup = session.awaitQuietCapture(STARTUP_QUIET_MS, STARTUP_MAX_WAIT_MS);
        debugLog.info("Autobaud/startup capture (" + startup.length() + " chars)");
        if (startupUi != null && !startup.isBlank()) {
            startupUi.showStartupMessage(startup);
        }
    }

    private static void sleepMs(long ms) throws InterruptedException {
        if (ms > 0) {
            Thread.sleep(ms);
        }
        checkInterrupted();
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException("TNC initialization interrupted");
        }
    }

    private static InitResult failed(HostSession session, String message) {
        return failed(null, session, message);
    }

    private static InitResult failed(CompatResult compat, HostSession session, String message) {
        HostSession open = (session != null && session.isOpen()) ? session : null;
        return new InitResult(Outcome.FAILED, compat, message, open, null);
    }
}

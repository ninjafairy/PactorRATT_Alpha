package com.pactorratt.alpha.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.pactorratt.alpha.logging.LoggingProgram;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.radio.Frequency;
import com.pactorratt.alpha.radio.FrequencyUnit;

import java.awt.Color;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Every setting this build keeps in {@code config/settings.json}: its key, how it is read and
 * written, and what happens when it is missing or unreadable (Settings compatibility in the
 * launcher's {@code pactorratt-changes.md}, item 7).
 *
 * <ul>
 * <li><b>Missing</b>: the key is absent, or its value is JSON {@code null}. A present empty string is
 *     a value.
 * <li><b>Unreadable</b>, and so treated as missing: a value of the wrong JSON type, a number that
 *     isn't a whole {@code int}, a choice this build doesn't know (such as {@code commitMode}
 *     {@code FAST}), or a colour {@link AppConfig#parseColorOrNull} rejects. The clamps in
 *     {@link AppConfig}'s setters, such as {@code textSize} into 8–28, are not unreadable.
 * <li>{@link Kind#PROMPT}: the default could change what PactorRATT sends on the air or how it talks
 *     to the TNC, so the user is asked at startup. {@link Kind#SILENT}: the default is taken, with a
 *     line in the debug log.
 * </ul>
 *
 * <p>Missing and unreadable are treated the same, except for {@code modem}. Missing means a file from
 * before there was a choice, so the default is right. A name this build doesn't know means another
 * modem is connected, and guessing would send it the wrong commands, so the user is asked.
 *
 * <p><b>Adding a setting:</b> add its field and default to {@link AppConfig}, then an entry here,
 * marked {@code PROMPT} or {@code SILENT}. Keys this build doesn't list are kept as they are.
 */
public final class KnownSettings {

    public enum Kind { PROMPT, SILENT }

    /** Result of reading one setting from the file. */
    public enum Read { OK, MISSING, UNREADABLE }

    /** The editor the startup prompt uses for a {@link Kind#PROMPT} setting. */
    public enum Editor {
        TEXT, MULTILINE, COM_PORT, BAUD_RATE, DATA_BITS, STOP_BITS, PARITY, FLOW_CONTROL,
        COMMIT_MODE, CHECKBOX, CQ_REPEAT, NUMBER, MODEM, NONE
    }

    public static final Set<String> PARITIES = Set.of("NONE", "EVEN", "ODD");
    public static final Set<String> FLOW_CONTROLS = Set.of("NONE", "RTS_CTS", "XON_XOFF");

    /** One setting. Values pass through {@link #value} and {@link #apply} as String, Integer, Boolean, or CommitMode. */
    public static final class Setting {
        private final String key;
        private final String alias;
        private final Kind kind;
        private final String label;
        private final Editor editor;
        /** Applies the JSON value to the config; false if it is unreadable. */
        private final Reader reader;
        private final Function<AppConfig, JsonElement> writer;
        private final Function<AppConfig, Object> getter;
        private final BiConsumer<AppConfig, Object> setter;
        private final Kind whenUnreadable;

        private Setting(String key, String alias, Kind kind, String label, Editor editor, Reader reader,
                        Function<AppConfig, JsonElement> writer,
                        Function<AppConfig, Object> getter, BiConsumer<AppConfig, Object> setter) {
            this(key, alias, kind, label, editor, reader, writer, getter, setter, kind);
        }

        private Setting(String key, String alias, Kind kind, String label, Editor editor, Reader reader,
                        Function<AppConfig, JsonElement> writer,
                        Function<AppConfig, Object> getter, BiConsumer<AppConfig, Object> setter,
                        Kind whenUnreadable) {
            this.whenUnreadable = whenUnreadable;
            this.key = key;
            this.alias = alias;
            this.kind = kind;
            this.label = label;
            this.editor = editor;
            this.reader = reader;
            this.writer = writer;
            this.getter = getter;
            this.setter = setter;
        }

        public String key() {
            return key;
        }

        public Kind kind() {
            return kind;
        }

        /** What to do about a value that is there but can't be used. */
        public Kind whenUnreadable() {
            return whenUnreadable;
        }

        public String label() {
            return label;
        }

        public Editor editor() {
            return editor;
        }

        /** The setting's current value in {@code config}. */
        public Object value(AppConfig config) {
            return getter.apply(config);
        }

        /** Sets the setting in {@code config} from an editor's value. */
        public void apply(AppConfig config, Object value) {
            setter.accept(config, value);
        }

        /** Reads this setting from {@code settings} into {@code config}, which keeps its default unless OK. */
        Read read(JsonObject settings, AppConfig config) {
            JsonElement value = present(settings, key);
            if (value == null && alias != null) {
                value = present(settings, alias);
            }
            if (value == null) {
                return Read.MISSING;
            }
            try {
                return reader.read(config, value) ? Read.OK : Read.UNREADABLE;
            } catch (RuntimeException e) {
                return Read.UNREADABLE;
            }
        }

        /** Sets this setting in {@code settings}, in place, and drops its old alias. */
        void write(JsonObject settings, AppConfig config) {
            settings.add(key, writer.apply(config));
            if (alias != null) {
                settings.remove(alias);
            }
        }

        private static JsonElement present(JsonObject settings, String name) {
            JsonElement value = settings.get(name);
            return value == null || value.isJsonNull() ? null : value;
        }
    }

    @FunctionalInterface
    private interface Reader {
        boolean read(AppConfig config, JsonElement value);
    }

    /** Every known setting, in the order a new file lists them. */
    public static final List<Setting> ALL = List.of(
            text("callsign", Kind.PROMPT, "Local callsign", Editor.TEXT,
                    AppConfig::getCallsign, AppConfig::setCallsign),
            new Setting("modem", null, Kind.SILENT, "Modem (this version doesn't have the saved one)",
                    Editor.MODEM,
                    (c, v) -> {
                        if (!isString(v) || !ModemDrivers.names().containsKey(v.getAsString())) {
                            return false;
                        }
                        c.setModem(v.getAsString());
                        return true;
                    },
                    c -> new JsonPrimitive(c.getModem()),
                    AppConfig::getModem, (c, v) -> c.setModem((String) v),
                    Kind.PROMPT),
            text("comPort", Kind.PROMPT, "COM port", Editor.COM_PORT,
                    AppConfig::getComPort, AppConfig::setComPort),
            integer("baudRate", Kind.PROMPT, "Baud", Editor.BAUD_RATE,
                    AppConfig::getBaudRate, AppConfig::setBaudRate),
            integer("dataBits", Kind.PROMPT, "Data bits", Editor.DATA_BITS,
                    AppConfig::getDataBits, AppConfig::setDataBits),
            integer("stopBits", Kind.PROMPT, "Stop bits", Editor.STOP_BITS,
                    AppConfig::getStopBits, AppConfig::setStopBits),
            choice("parity", Kind.PROMPT, "Parity", Editor.PARITY, PARITIES,
                    AppConfig::getParity, AppConfig::setParity),
            choice("flowControl", Kind.PROMPT, "Flow control", Editor.FLOW_CONTROL, FLOW_CONTROLS,
                    AppConfig::getFlowControl, AppConfig::setFlowControl),
            new Setting("commitMode", null, Kind.PROMPT, "Commit mode", Editor.COMMIT_MODE,
                    (c, v) -> {
                        if (!isString(v)) {
                            return false;
                        }
                        for (CommitMode mode : CommitMode.values()) {
                            if (mode.name().equals(v.getAsString())) {
                                c.setCommitMode(mode);
                                return true;
                            }
                        }
                        return false;
                    },
                    c -> new JsonPrimitive(c.getCommitMode().name()),
                    AppConfig::getCommitMode, (c, v) -> c.setCommitMode((CommitMode) v)),
            bool("listenOnStart", Kind.PROMPT, "Listen on start (open FEC/Monitor once the TNC connects)",
                    AppConfig::isListenOnStart, AppConfig::setListenOnStart),
            bool("autoConnectTnc", Kind.PROMPT, "Autoconnect (connect to the TNC at startup)",
                    AppConfig::isAutoConnectTnc, AppConfig::setAutoConnectTnc),
            // SILENT: the default sends nothing, which is what builds without this setting did.
            bool("xmitEnableOnLaunch", Kind.SILENT, "XMIT enable on launch",
                    AppConfig::isXmitEnableOnLaunch, AppConfig::setXmitEnableOnLaunch),
            bool("debugLogEnabled", Kind.SILENT, "Debug log",
                    AppConfig::isDebugLogEnabled, AppConfig::setDebugLogEnabled),
            // The spaced name is already on disk. displayStartup is read too, and dropped on save.
            new Setting("Display Startup", "displayStartup", Kind.SILENT, "Display startup", Editor.CHECKBOX,
                    (c, v) -> {
                        if (!isBoolean(v)) {
                            return false;
                        }
                        c.setDisplayStartup(v.getAsBoolean());
                        return true;
                    },
                    c -> new JsonPrimitive(c.isDisplayStartup()),
                    AppConfig::isDisplayStartup, (c, v) -> c.setDisplayStartup((Boolean) v)),
            bool("onlyOneArqWindow", Kind.SILENT, "Only 1 ARQ window",
                    AppConfig::isOnlyOneArqWindow, AppConfig::setOnlyOneArqWindow),
            bool("closeFecOnArqLink", Kind.PROMPT, "Close FEC on ARQ (turn Listen off when an ARQ link starts)",
                    AppConfig::isCloseFecOnArqLink, AppConfig::setCloseFecOnArqLink),
            bool("suppressConnectFrames", Kind.SILENT, "Suppress connect frames",
                    AppConfig::isSuppressConnectFrames, AppConfig::setSuppressConnectFrames),
            integer("transcriptTimestamp", Kind.SILENT, "Transcript timestamps", Editor.NONE,
                    AppConfig::getTranscriptTimestamp, AppConfig::setTranscriptTimestamp),
            bool("sendAllOnCho", Kind.PROMPT, "Send all on CHO (send Compose before a changeover or disconnect)",
                    AppConfig::isSendAllOnCho, AppConfig::setSendAllOnCho),
            text("cannedHandoverText", Kind.PROMPT, "Canned handover", Editor.TEXT,
                    AppConfig::getCannedHandoverText, AppConfig::setCannedHandoverText),
            text("cannedDisconnectText", Kind.PROMPT, "Canned disconnect", Editor.TEXT,
                    AppConfig::getCannedDisconnectText, AppConfig::setCannedDisconnectText),
            text("cannedCqText", Kind.PROMPT, "CQ text", Editor.MULTILINE,
                    AppConfig::getCannedCqText, AppConfig::setCannedCqText),
            text("cannedCqFooter", Kind.PROMPT, "CQ footer", Editor.MULTILINE,
                    AppConfig::getCannedCqFooter, AppConfig::setCannedCqFooter),
            text("awayMsg", Kind.PROMPT, "Away message", Editor.MULTILINE,
                    AppConfig::getAwayMsg, AppConfig::setAwayMsg),
            integer("wrapColumns", Kind.PROMPT, "Wrap columns (sent to the TNC as AA)", Editor.NUMBER,
                    AppConfig::getWrapColumns, AppConfig::setWrapColumns),
            color("outgoingText", Kind.SILENT, "Text outgoing color",
                    AppConfig::getOutgoingText, AppConfig::setOutgoingText),
            color("incomingText", Kind.SILENT, "Text incoming color",
                    AppConfig::getIncomingText, AppConfig::setIncomingText),
            integer("textSize", Kind.SILENT, "Text size", Editor.NONE,
                    AppConfig::getTextSize, AppConfig::setTextSize),
            integer("cqRepeat", Kind.PROMPT, "CQ repeat", Editor.CQ_REPEAT,
                    AppConfig::getCqRepeat, AppConfig::setCqRepeat),
            // SILENT: the frequency is only shown. Nothing here reaches the TNC or the radio.
            new Setting("frequencyKhz", null, Kind.SILENT, "Frequency", Editor.NONE,
                    KnownSettings::readFrequency,
                    c -> new JsonPrimitive(frequencyNumber(c.getFrequency())),
                    AppConfig::getFrequency, (c, v) -> c.setFrequency((Frequency) v)),
            choice("frequencyUnit", Kind.SILENT, "Frequency unit", Editor.NONE, FrequencyUnit.SUFFIXES,
                    c -> c.getFrequencyUnit().suffix(),
                    (c, v) -> c.setFrequencyUnit(FrequencyUnit.ofSuffix(v))),
            // SILENT: logging never reaches the TNC or the radio.
            choice("loggingProgram", Kind.SILENT, "Logging program", Editor.NONE, LoggingProgram.KEYS,
                    c -> c.getLoggingProgram().key(),
                    (c, v) -> c.setLoggingProgram(LoggingProgram.ofKey(v))),
            text("logPower", Kind.SILENT, "Last logged power", Editor.NONE,
                    AppConfig::getLogPower, AppConfig::setLogPower),
            bool("buddiesExpanded", Kind.SILENT, "Buddies expanded",
                    AppConfig::isBuddiesExpanded, AppConfig::setBuddiesExpanded),
            bool("heardExpanded", Kind.SILENT, "Heard expanded",
                    AppConfig::isHeardExpanded, AppConfig::setHeardExpanded),
            bool("mentionedExpanded", Kind.SILENT, "Mentioned expanded",
                    AppConfig::isMentionedExpanded, AppConfig::setMentionedExpanded),
            text("windowMain", Kind.SILENT, "Main window placement", Editor.NONE,
                    AppConfig::getWindowMain, AppConfig::setWindowMain),
            text("windowArq", Kind.SILENT, "ARQ window placement", Editor.NONE,
                    AppConfig::getWindowArq, AppConfig::setWindowArq),
            text("windowFec", Kind.SILENT, "FEC window placement", Editor.NONE,
                    AppConfig::getWindowFec, AppConfig::setWindowFec)
    );

    private KnownSettings() {
    }

    private static Setting text(String key, Kind kind, String label, Editor editor,
                                Function<AppConfig, String> get, BiConsumer<AppConfig, String> set) {
        return new Setting(key, null, kind, label, editor,
                (c, v) -> {
                    if (!isString(v)) {
                        return false;
                    }
                    set.accept(c, v.getAsString());
                    return true;
                },
                c -> new JsonPrimitive(nullToEmpty(get.apply(c))),
                get::apply, (c, v) -> set.accept(c, (String) v));
    }

    private static Setting choice(String key, Kind kind, String label, Editor editor, Set<String> allowed,
                                  Function<AppConfig, String> get, BiConsumer<AppConfig, String> set) {
        return new Setting(key, null, kind, label, editor,
                (c, v) -> {
                    if (!isString(v) || !allowed.contains(v.getAsString())) {
                        return false;
                    }
                    set.accept(c, v.getAsString());
                    return true;
                },
                c -> new JsonPrimitive(nullToEmpty(get.apply(c))),
                get::apply, (c, v) -> set.accept(c, (String) v));
    }

    private interface IntGetter {
        int get(AppConfig config);
    }

    private interface IntSetter {
        void set(AppConfig config, int value);
    }

    private static Setting integer(String key, Kind kind, String label, Editor editor, IntGetter get, IntSetter set) {
        return new Setting(key, null, kind, label, editor,
                (c, v) -> {
                    Integer whole = wholeInt(v);
                    if (whole == null) {
                        return false;
                    }
                    set.set(c, whole);
                    return true;
                },
                c -> new JsonPrimitive(get.get(c)),
                get::get, (c, v) -> set.set(c, (Integer) v));
    }

    private interface BoolGetter {
        boolean get(AppConfig config);
    }

    private interface BoolSetter {
        void set(AppConfig config, boolean value);
    }

    private static Setting bool(String key, Kind kind, String label, BoolGetter get, BoolSetter set) {
        return new Setting(key, null, kind, label, Editor.CHECKBOX,
                (c, v) -> {
                    if (!isBoolean(v)) {
                        return false;
                    }
                    set.set(c, v.getAsBoolean());
                    return true;
                },
                c -> new JsonPrimitive(get.get(c)),
                get::get, (c, v) -> set.set(c, (Boolean) v));
    }

    private static Setting color(String key, Kind kind, String label,
                                 Function<AppConfig, Color> get, BiConsumer<AppConfig, Color> set) {
        return new Setting(key, null, kind, label, Editor.NONE,
                (c, v) -> {
                    Color parsed = isString(v) ? AppConfig.parseColorOrNull(v.getAsString()) : null;
                    if (parsed == null) {
                        return false;
                    }
                    set.accept(c, parsed);
                    return true;
                },
                c -> new JsonPrimitive(AppConfig.formatColor(get.apply(c))),
                c -> AppConfig.formatColor(get.apply(c)),
                (c, v) -> set.accept(c, AppConfig.parseColorOrNull((String) v)));
    }

    /** A kHz number in range, or 0 for none entered yet. */
    private static boolean readFrequency(AppConfig config, JsonElement v) {
        if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber()) {
            return false;
        }
        BigDecimal khz = v.getAsBigDecimal();
        if (khz.signum() == 0) {
            config.setFrequency(null);
            return true;
        }
        Frequency frequency = Frequency.ofKhz(khz);
        if (frequency == null) {
            return false;
        }
        config.setFrequency(frequency);
        return true;
    }

    /** Written plainly, such as 14068.5 or 14000. A bare stripTrailingZeros would write 1.4E+4. */
    private static BigDecimal frequencyNumber(Frequency frequency) {
        return frequency == null ? BigDecimal.ZERO : new BigDecimal(frequency.digits(FrequencyUnit.KHZ));
    }

    private static boolean isString(JsonElement v) {
        return v.isJsonPrimitive() && v.getAsJsonPrimitive().isString();
    }

    private static boolean isBoolean(JsonElement v) {
        return v.isJsonPrimitive() && v.getAsJsonPrimitive().isBoolean();
    }

    /** A JSON number that is a whole number within {@code int} range, or null. */
    static Integer wholeInt(JsonElement v) {
        if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        try {
            BigDecimal number = v.getAsBigDecimal();
            return number.stripTrailingZeros().intValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            return null;
        }
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}

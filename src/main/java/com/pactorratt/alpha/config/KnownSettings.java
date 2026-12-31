package com.pactorratt.alpha.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.pactorratt.alpha.logging.LoggingProgram;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.ModemOption;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.radio.Frequency;
import com.pactorratt.alpha.radio.FrequencyUnit;

import java.awt.Color;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 *     to the modem, so the user is asked at startup. {@link Kind#SILENT}: the default is taken, with a
 *     line in the debug log.
 * </ul>
 *
 * <p>Missing and unreadable are treated the same, except for {@code modem}. Missing means a file from
 * before there was a choice, so the default is right. A name this build doesn't know means another
 * modem is connected, and guessing would send it the wrong commands, so the user is asked.
 *
 * <p><b>Adding a setting:</b> add its field and default to {@link AppConfig}, then an entry here,
 * marked {@code PROMPT} or {@code SILENT}, and a row in the {@code SettingsDialog}. A {@code PROMPT} one also gets
 * the name it has there. Keys this build doesn't list are kept as they are.
 *
 * <p>A modem's own options come from its {@link ModemType}, and {@link FecSettings} adds to them.
 * Only the selected modem's are asked for, and one that was never set up isn't written.
 */
public final class KnownSettings {

    static final String CALLSIGN = "packetCallsign";
    /**
     * Under the name of the only callsign there was up to 0.0.122. Such a version sends it in Pactor, so it has the right one
     * when the user goes back to it.
     */
    static final String PACTOR_CALLSIGN = "callsign";

    public enum Kind { PROMPT, SILENT }

    /** Result of reading one setting from the file. */
    public enum Read { OK, MISSING, UNREADABLE }

    /** The editor the startup prompt uses for a {@link Kind#PROMPT} setting. */
    public enum Editor {
        TEXT, MULTILINE, COMMIT_MODE, CHECKBOX, CQ_REPEAT, MODEM,
        /** By the kind of {@link Setting#option}. */
        OPTION,
        NONE
    }

    /**
     * What the user sees when asked for a setting: the same words as in the settings window.
     *
     * @param page   its page there
     * @param label  in front of it. Settings that follow each other can share one.
     * @param beside behind it. For a check box, what ticking it does. May be empty.
     */
    public record Name(String page, String label, String beside) {
    }

    /** One setting. Values pass through {@link #value} and {@link #apply} as String, Integer, Boolean, or CommitMode. */
    public static final class Setting {
        private final String key;
        private final String alias;
        private final Kind kind;
        private final Name name;
        private final Editor editor;
        /** Applies the JSON value to the config; false if it is unreadable. */
        private final Reader reader;
        private final Function<AppConfig, JsonElement> writer;
        private final Function<AppConfig, Object> getter;
        private final BiConsumer<AppConfig, Object> setter;
        private final Kind whenUnreadable;
        /** The modem it belongs to and what it sets there, or null for one of the program's own. */
        private final String modemId;
        private final ModemOption<?> option;

        private Setting(String key, Kind kind, Editor editor, Reader reader, Function<AppConfig, JsonElement> writer,
                        Function<AppConfig, Object> getter, BiConsumer<AppConfig, Object> setter) {
            this(key, null, kind, null, editor, reader, writer, getter, setter, kind, null, null);
        }

        private Setting(String key, String alias, Kind kind, Name name, Editor editor, Reader reader,
                        Function<AppConfig, JsonElement> writer,
                        Function<AppConfig, Object> getter, BiConsumer<AppConfig, Object> setter,
                        Kind whenUnreadable, String modemId, ModemOption<?> option) {
            this.whenUnreadable = whenUnreadable;
            this.modemId = modemId;
            this.option = option;
            this.key = key;
            this.alias = alias;
            this.kind = kind;
            this.name = name;
            this.editor = editor;
            this.reader = reader;
            this.writer = writer;
            this.getter = getter;
            this.setter = setter;
        }

        private Setting named(String page, String label, String beside) {
            return new Setting(key, alias, kind, new Name(page, label, beside), editor, reader, writer, getter, setter,
                    whenUnreadable, modemId, option);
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

        /** Null for one the user is never asked for, and for a modem's {@link #option}, which has its own. */
        public Name name() {
            return name;
        }

        public Editor editor() {
            return editor;
        }

        /** True when it is normal that the file doesn't have it: the modem keeps it until the user sets one. */
        boolean mayBeAbsent() {
            return option != null && option.standard() == null;
        }

        /** The option this is, for {@link Editor#OPTION}. */
        public ModemOption<?> option() {
            return option;
        }

        /** The setting's current value in {@code config}. */
        public Object value(AppConfig config) {
            return getter.apply(config);
        }

        /** Sets the setting in {@code config} from an editor's value. */
        public void apply(AppConfig config, Object value) {
            setter.accept(config, value);
        }

        private String section() {
            return modemId == null ? "" : ModemDrivers.settingsSection(modemId);
        }

        /** Reads this setting from {@code file} into {@code config}, which keeps its default unless OK. */
        Read read(JsonObject file, AppConfig config) {
            JsonElement value = saved(file);
            if (value == null) {
                return Read.MISSING;
            }
            try {
                return reader.read(config, value) ? Read.OK : Read.UNREADABLE;
            } catch (RuntimeException e) {
                return Read.UNREADABLE;
            }
        }

        /** What the file has for this setting, or null when it is missing. */
        JsonElement saved(JsonObject file) {
            JsonObject settings = file;
            if (!section().isEmpty()) {
                if (!(present(file, section()) instanceof JsonObject own)) {
                    return null;
                }
                settings = own;
            }
            JsonElement value = present(settings, key);
            return value == null && alias != null ? present(settings, alias) : value;
        }

        /** Sets this setting in {@code file}, in place, and drops its old alias. */
        void write(JsonObject file, AppConfig config) {
            JsonObject settings = file;
            if (!section().isEmpty()) {
                if (config.modemOptions(modemId).isEmpty()) {
                    return;
                }
                if (!(present(file, section()) instanceof JsonObject)) {
                    file.add(section(), new JsonObject());
                }
                settings = file.getAsJsonObject(section());
            }
            if (mayBeAbsent() && value(config) == null) {
                settings.remove(key);
            } else {
                settings.add(key, writer.apply(config));
            }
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

    private final List<Setting> program;
    private final Map<String, List<Setting>> options = new LinkedHashMap<>();

    /** @param modems the modems to know the options of */
    public KnownSettings(ModemDrivers modems) {
        program = programSettings(modems);
        for (ModemType type : modems.types()) {
            List<Setting> own = new ArrayList<>();
            for (ModemOption<?> option : type.options()) {
                own.add(option(type.id(), option));
            }
            // Not asked for: without them FEC goes out the standard way, as it did before they were there.
            if (type.fec().any()) {
                FecSettings.ALL.forEach(option -> own.add(option(type.id(), option)));
            }
            options.put(type.id(), List.copyOf(own));
        }
    }

    /** The program's own, in the order a new file lists them. */
    public List<Setting> program() {
        return program;
    }

    /** One modem's own. Empty for one this build doesn't have. */
    public List<Setting> options(String modemId) {
        return options.getOrDefault(modemId, List.of());
    }

    /** Every setting, in the order a new file lists them. */
    public List<Setting> all() {
        List<Setting> all = new ArrayList<>(program);
        options.values().forEach(all::addAll);
        return all;
    }

    private static List<Setting> programSettings(ModemDrivers modems) {
        return List.of(
            // SILENT: without a Pactor callsign there is a window of its own at startup, and it asks for both.
            text(CALLSIGN, Kind.SILENT, Editor.NONE, AppConfig::getCallsign, AppConfig::setCallsign),
            text(PACTOR_CALLSIGN, Kind.SILENT, Editor.NONE, AppConfig::getPactorCallsign, AppConfig::setPactorCallsign),
            // Those that are asked for, in the order of the settings window.
            bool("autoConnectTnc", Kind.PROMPT, AppConfig::isAutoConnectTnc, AppConfig::setAutoConnectTnc)
                    .named("Connecting", "When PactorRATT starts", "Connect to the modem"),
            bool("listenOnStart", Kind.PROMPT, AppConfig::isListenOnStart, AppConfig::setListenOnStart)
                    .named("Connecting", "When PactorRATT starts", "Open the FEC window once connected"),
            bool("closeFecOnArqLink", Kind.PROMPT, AppConfig::isCloseFecOnArqLink, AppConfig::setCloseFecOnArqLink)
                    .named("Connecting", "When a link starts", "Close the FEC window"),
            new Setting("commitMode", Kind.PROMPT, Editor.COMMIT_MODE,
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
                    AppConfig::getCommitMode, (c, v) -> c.setCommitMode((CommitMode) v))
                    .named("Chat", "Enter key", ""),
            bool("sendAllOnCho", Kind.PROMPT, AppConfig::isSendAllOnCho, AppConfig::setSendAllOnCho)
                    .named("Chat", "Changeover, disconnect", "Send what is still in Compose first"),
            text("cannedHandoverText", Kind.PROMPT, Editor.TEXT,
                    AppConfig::getCannedHandoverText, AppConfig::setCannedHandoverText).named("Canned text", "Changeover", ""),
            text("cannedDisconnectText", Kind.PROMPT, Editor.TEXT,
                    AppConfig::getCannedDisconnectText, AppConfig::setCannedDisconnectText).named("Canned text", "Disconnect", ""),
            text("awayMsg", Kind.PROMPT, Editor.MULTILINE, AppConfig::getAwayMsg, AppConfig::setAwayMsg)
                    .named("Canned text", "Away message", ""),
            // The settings window has a button for the CQ, so these three have names of their own.
            text("cannedCqText", Kind.PROMPT, Editor.MULTILINE, AppConfig::getCannedCqText, AppConfig::setCannedCqText)
                    .named("Canned text", "CQ text", ""),
            integer("cqRepeat", Kind.PROMPT, Editor.CQ_REPEAT, AppConfig::getCqRepeat, AppConfig::setCqRepeat)
                    .named("Canned text", "Repeat CQ text", "times"),
            text("cannedCqFooter", Kind.PROMPT, Editor.MULTILINE, AppConfig::getCannedCqFooter, AppConfig::setCannedCqFooter)
                    .named("Canned text", "CQ footer", ""),
            new Setting("modem", null, Kind.SILENT, new Name("Modem", "Modem", "This version doesn't have the saved one."),
                    Editor.MODEM,
                    (c, v) -> {
                        if (!isString(v) || !modems.has(v.getAsString())) {
                            return false;
                        }
                        c.setModem(v.getAsString());
                        return true;
                    },
                    c -> new JsonPrimitive(c.getModem()),
                    AppConfig::getModem, (c, v) -> c.setModem((String) v),
                    Kind.PROMPT, null, null),
            bool("debugLogEnabled", Kind.SILENT, AppConfig::isDebugLogEnabled, AppConfig::setDebugLogEnabled),
            bool("onlyOneArqWindow", Kind.SILENT, AppConfig::isOnlyOneArqWindow, AppConfig::setOnlyOneArqWindow),
            bool("suppressConnectFrames", Kind.SILENT, AppConfig::isSuppressConnectFrames, AppConfig::setSuppressConnectFrames),
            integer("transcriptTimestamp", Kind.SILENT, Editor.NONE,
                    AppConfig::getTranscriptTimestamp, AppConfig::setTranscriptTimestamp),
            text("transcriptFolder", Kind.SILENT, Editor.NONE, AppConfig::getTranscriptFolder, AppConfig::setTranscriptFolder),
            color("outgoingText", Kind.SILENT, AppConfig::getOutgoingText, AppConfig::setOutgoingText),
            color("incomingText", Kind.SILENT, AppConfig::getIncomingText, AppConfig::setIncomingText),
            integer("textSize", Kind.SILENT, Editor.NONE, AppConfig::getTextSize, AppConfig::setTextSize),
            integer("buddyNameWidth", Kind.SILENT, Editor.NONE, AppConfig::getBuddyNameWidth, AppConfig::setBuddyNameWidth),
            // SILENT: the frequency is only shown. Nothing here reaches the modem or the radio.
            new Setting("frequencyKhz", Kind.SILENT, Editor.NONE,
                    KnownSettings::readFrequency,
                    c -> new JsonPrimitive(frequencyNumber(c.getFrequency())),
                    AppConfig::getFrequency, (c, v) -> c.setFrequency((Frequency) v)),
            choice("frequencyUnit", Kind.SILENT, FrequencyUnit.SUFFIXES,
                    c -> c.getFrequencyUnit().suffix(),
                    (c, v) -> c.setFrequencyUnit(FrequencyUnit.ofSuffix(v))),
            // SILENT: on-air reports only go to a server, and are off without this.
            bool("onAirReports", Kind.SILENT, AppConfig::isOnAirReports, AppConfig::setOnAirReports),
            text("gridSquare", Kind.SILENT, Editor.NONE, AppConfig::getGridSquare, AppConfig::setGridSquare),
            text("onAirStatus", Kind.SILENT, Editor.NONE, AppConfig::getOnAirStatus, AppConfig::setOnAirStatus),
            text("stationId", Kind.SILENT, Editor.NONE, AppConfig::getStationId, AppConfig::setStationId),
            // SILENT: logging never reaches the modem or the radio.
            choice("loggingProgram", Kind.SILENT, LoggingProgram.KEYS,
                    c -> c.getLoggingProgram().key(),
                    (c, v) -> c.setLoggingProgram(LoggingProgram.ofKey(v))),
            text("logPower", Kind.SILENT, Editor.NONE, AppConfig::getLogPower, AppConfig::setLogPower),
            bool("buddiesExpanded", Kind.SILENT, AppConfig::isBuddiesExpanded, AppConfig::setBuddiesExpanded),
            bool("heardExpanded", Kind.SILENT, AppConfig::isHeardExpanded, AppConfig::setHeardExpanded),
            bool("mentionedExpanded", Kind.SILENT, AppConfig::isMentionedExpanded, AppConfig::setMentionedExpanded),
            text("windowMain", Kind.SILENT, Editor.NONE, AppConfig::getWindowMain, AppConfig::setWindowMain),
            text("windowArq", Kind.SILENT, Editor.NONE, AppConfig::getWindowArq, AppConfig::setWindowArq),
            text("windowFec", Kind.SILENT, Editor.NONE, AppConfig::getWindowFec, AppConfig::setWindowFec)
        );
    }

    private static <T> Setting option(String modemId, ModemOption<T> option) {
        Function<AppConfig, T> get = c -> c.modemOptions(modemId).get(option);
        Kind kind = option.asked() ? Kind.PROMPT : Kind.SILENT;
        return new Setting(option.key(), option.formerKey(), kind, null, Editor.OPTION,
                (c, v) -> {
                    T value = parse(option, v);
                    if (value == null) {
                        return false;
                    }
                    c.modemOptions(modemId).set(option, value);
                    return true;
                },
                c -> json(get.apply(c)),
                get::apply, (c, v) -> c.modemOptions(modemId).set(option, cast(v)), kind, modemId, option);
    }

    /** The value as the option's own type, or null when it can't be read as one. */
    private static <T> T parse(ModemOption<T> option, JsonElement v) {
        return switch (option.kind()) {
            case COM_PORT, TEXT -> isString(v) ? cast(v.getAsString()) : null;
            case CHOICE -> isString(v) && option.choices().contains(KnownSettings.<T>cast(v.getAsString()))
                    ? cast(v.getAsString()) : null;
            case NUMBER -> cast(wholeInt(v));
            case SWITCH -> isBoolean(v) ? cast(v.getAsBoolean()) : null;
        };
    }

    private static JsonElement json(Object value) {
        return value instanceof Boolean on ? new JsonPrimitive(on)
                : value instanceof Integer number ? new JsonPrimitive(number)
                : new JsonPrimitive(String.valueOf(value));
    }

    /** Safe where it is used: an option's kind fixes its type. */
    @SuppressWarnings("unchecked")
    private static <T> T cast(Object value) {
        return (T) value;
    }

    private static Setting text(String key, Kind kind, Editor editor,
                                Function<AppConfig, String> get, BiConsumer<AppConfig, String> set) {
        return new Setting(key, kind, editor,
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

    private static Setting choice(String key, Kind kind, Set<String> allowed,
                                  Function<AppConfig, String> get, BiConsumer<AppConfig, String> set) {
        return new Setting(key, kind, Editor.NONE,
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

    private static Setting integer(String key, Kind kind, Editor editor, IntGetter get, IntSetter set) {
        return new Setting(key, kind, editor,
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

    private static Setting bool(String key, Kind kind, BoolGetter get, BoolSetter set) {
        return new Setting(key, kind, Editor.CHECKBOX,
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

    private static Setting color(String key, Kind kind, Function<AppConfig, Color> get, BiConsumer<AppConfig, Color> set) {
        return new Setting(key, kind, Editor.NONE,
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

package com.pactorratt.alpha.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.radio.Callsign;
import com.pactorratt.alpha.radio.Frequency;
import com.pactorratt.alpha.radio.FrequencyUnit;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/**
 * Persistence in {@code config/} beside the jar.
 *
 * <p>{@code settings.json} is read and written with Gson, as a JSON tree: the settings this build
 * knows ({@link KnownSettings}) are set on the tree that was loaded, and the whole tree is saved, so
 * settings from a newer build survive whatever their type. The reader is lenient, so files the old
 * hand-written writer produced, raw tabs and all, still load; the writer always produces strict JSON.
 * A file that can't be parsed at all is never rewritten in place: startup sets it aside as
 * {@code settings.bad.json}.
 */
public final class ConfigStore {

    /** New installs: one {@code CALLSIGN|Name} line. Blank name keeps the delimiter. */
    private static final String DEFAULT_BUDDIES = "N0CALL|\r\nKJ7RBS|\r\n";

    public static final int MONITOR_LIST_CAP = 12;

    public static final String SETTINGS_FILE = "settings.json";
    public static final String SETTINGS_BAD_FILE = "settings.bad.json";

    /**
     * Pretty, strict, and without HTML escaping, so {@code <>&='} stay readable in the file. Nulls
     * are written, so an unknown setting holding one comes back as it was.
     */
    private static final Gson SETTINGS_GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .serializeNulls()
            .create();

    /** What {@link #read()} found. */
    public enum LoadState {
        /** No {@code settings.json}, as on a fresh install: every default, no prompt. */
        NO_FILE,
        /** Parsed. Some settings may still be missing or unreadable. */
        LOADED,
        /** Not a JSON object even to the lenient reader. Startup sets it aside. */
        UNPARSEABLE,
        /** The file is there but couldn't be read. Defaults, and it isn't saved over this run. */
        READ_FAILED
    }

    /**
     * @param config   the settings to start with: what the file held, and defaults for the rest
     * @param toPrompt settings that were missing or unreadable and that the user must be asked for,
     *                 with the selected modem's options last; empty unless {@code state} is {@code LOADED}
     * @param optionsToPrompt the same for each modem's own options, by its ID, in case the user is asked
     *                 for the modem too and picks another
     * @param notes    lines for the debug log, such as silent defaults
     * @param strict   false when the file wasn't strict JSON in UTF-8, so startup saves it once
     */
    public record LoadResult(LoadState state, AppConfig config, List<KnownSettings.Setting> toPrompt,
                             Map<String, List<KnownSettings.Setting>> optionsToPrompt,
                             List<String> notes, boolean strict) {

        private static LoadResult defaults(LoadState state, AppConfig config, List<String> notes, boolean strict) {
            return new LoadResult(state, config, List.of(), Map.of(), notes, strict);
        }
    }

    /** What {@link #setAside()} managed. */
    public enum SetAside { RENAMED, COPIED, FAILED }

    private final ModemDrivers modems;
    private final KnownSettings known;
    private final Path configDir;
    private final Path settingsFile;
    private final Path buddiesFile;
    private final Path heardFile;
    private final Path mentionedFile;
    private final Path frequenciesFile;

    /** The tree last loaded or saved; saves start from it so unknown settings survive. */
    private JsonObject settingsBase;
    /** Set when the file on disk must not be overwritten this run; the reason saves give. */
    private String savesBlocked;

    public static Path configDir(Path portableRoot) {
        return portableRoot.resolve("config");
    }

    /** @param modems whose options to read and save */
    public ConfigStore(Path portableRoot, ModemDrivers modems) {
        this.modems = modems;
        this.known = new KnownSettings(modems);
        this.configDir = configDir(portableRoot);
        this.settingsFile = configDir.resolve(SETTINGS_FILE);
        this.buddiesFile = configDir.resolve("buddies.json");
        this.heardFile = configDir.resolve("heard.json");
        this.mentionedFile = configDir.resolve("mentioned.json");
        this.frequenciesFile = configDir.resolve("frequencies.txt");
    }

    public Path configDir() {
        return configDir;
    }

    public Path settingsFile() {
        return settingsFile;
    }

    public Path buddiesFile() {
        return buddiesFile;
    }

    public Path heardFile() {
        return heardFile;
    }

    public Path mentionedFile() {
        return mentionedFile;
    }

    public Path frequenciesFile() {
        return frequenciesFile;
    }

    /** Missing file → empty list. Most-recent-first. Caps at {@link #MONITOR_LIST_CAP}. */
    public List<String> loadMonitorList(Path file) {
        List<String> calls = new ArrayList<>();
        if (file == null || !Files.isRegularFile(file)) {
            return calls;
        }
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8).trim();
            if (text.startsWith("[")) {
                String body = text.substring(1, text.endsWith("]") ? text.length() - 1 : text.length());
                for (String part : body.split(",")) {
                    String s = part.trim();
                    if (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2) {
                        appendMonitorCall(calls, s.substring(1, s.length() - 1));
                    }
                }
            }
        } catch (IOException ignored) {
            return calls;
        }
        return calls;
    }

    public void saveMonitorList(Path file, List<String> calls) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("[\r\n");
        List<String> capped = new ArrayList<>();
        if (calls != null) {
            for (String call : calls) {
                appendMonitorCall(capped, call);
            }
        }
        for (int i = 0; i < capped.size(); i++) {
            sb.append("  \"").append(escape(capped.get(i))).append('"');
            if (i + 1 < capped.size()) {
                sb.append(',');
            }
            sb.append("\r\n");
        }
        sb.append("]\r\n");
        SafeFile.write(file, sb.toString());
    }

    /** Keeps existing order; skips blanks and duplicates; stops at {@link #MONITOR_LIST_CAP}. */
    private static void appendMonitorCall(List<String> calls, String raw) {
        if (raw == null) {
            return;
        }
        String call = raw.trim().toUpperCase(Locale.ROOT);
        if (call.isEmpty() || calls.contains(call) || calls.size() >= MONITOR_LIST_CAP) {
            return;
        }
        calls.add(call);
    }

    /**
     * Reads {@code settings.json} without changing anything on disk. The parsed tree is kept as the
     * base for {@link #save}.
     */
    public synchronized LoadResult read() {
        AppConfig config = new AppConfig();
        settingsBase = null;
        savesBlocked = null;
        if (!Files.isRegularFile(settingsFile)) {
            return LoadResult.defaults(LoadState.NO_FILE, config, List.of(), true);
        }
        List<String> notes = new ArrayList<>();
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(settingsFile);
        } catch (IOException e) {
            savesBlocked = SETTINGS_FILE + " couldn't be read at startup, so it isn't saved over.";
            notes.add("Couldn't read " + SETTINGS_FILE + " (" + e + "); using defaults and not saving over it");
            return LoadResult.defaults(LoadState.READ_FAILED, config, notes, true);
        }
        boolean strict = true;
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            text = new String(bytes, StandardCharsets.UTF_8);
            strict = false;
            notes.add(SETTINGS_FILE + " isn't valid UTF-8; bad bytes were replaced");
        }
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
            strict = false;
        }
        JsonElement root;
        try {
            root = parseStrict(text);
        } catch (IOException | RuntimeException e) {
            strict = false;
            try {
                root = JsonParser.parseString(text);
            } catch (RuntimeException e2) {
                root = null;
            }
        }
        if (root == null || !root.isJsonObject()) {
            return LoadResult.defaults(LoadState.UNPARSEABLE, config, notes, strict);
        }
        JsonObject settings = root.getAsJsonObject();
        List<KnownSettings.Setting> toPrompt = new ArrayList<>(readAll(known.program(), settings, config, notes));
        if (!(settings.get(KnownSettings.CALLSIGN) instanceof JsonPrimitive saved && saved.isString())) {
            splitCallsign(config, notes);
        }
        Map<String, List<KnownSettings.Setting>> optionsToPrompt = new LinkedHashMap<>();
        for (ModemType type : modems.types()) {
            // Another modem's are only of interest once it is picked.
            boolean selected = type.id().equals(config.getModem());
            optionsToPrompt.put(type.id(),
                    readAll(known.options(type.id()), settings, config, selected ? notes : new ArrayList<>()));
        }
        toPrompt.addAll(optionsToPrompt.getOrDefault(config.getModem(), List.of()));
        if (!strict) {
            notes.add(SETTINGS_FILE + " wasn't strict JSON; it is saved once at startup");
        }
        settingsBase = settings;
        return new LoadResult(LoadState.LOADED, config, List.copyOf(toPrompt), optionsToPrompt, notes, strict);
    }

    /**
     * Files of versions up to 0.0.122 have one callsign, for everything. In Pactor, it stays what it was on the air. As the
     * other one, it also has to be what the modem takes there.
     */
    private void splitCallsign(AppConfig config, List<String> notes) {
        String one = config.getPactorCallsign();
        if (one.isEmpty()) {
            return;
        }
        config.setCallsign(one);
        config.setPactorCallsign(Callsign.withoutPacketParts(one));
        ModemType modem = modems.type(config.getModem());
        if (config.ownCalls().callsignProblem(modem.callsignUse() == null ? modems.types() : List.of(modem)) != null) {
            config.setCallsign(Callsign.bare(one));
        }
        notes.add("The callsign was " + one + ". Now Callsign is " + config.getCallsign() + " and Pactor Callsign "
                + config.getPactorCallsign());
    }

    /** Reads these settings into {@code config}. @return the ones to ask the user for */
    private static List<KnownSettings.Setting> readAll(List<KnownSettings.Setting> known, JsonObject settings,
                                                       AppConfig config, List<String> notes) {
        List<KnownSettings.Setting> toPrompt = new ArrayList<>();
        for (KnownSettings.Setting setting : known) {
            KnownSettings.Read read = setting.read(settings, config);
            if (read == KnownSettings.Read.OK) {
                continue;
            }
            boolean missing = read == KnownSettings.Read.MISSING;
            if (missing && setting.mayBeAbsent()) {
                continue;
            }
            String what = SETTINGS_FILE + ": " + setting.key() + " is "
                    + (missing ? "missing" : "unreadable (" + setting.saved(settings) + ")");
            if ((missing ? setting.kind() : setting.whenUnreadable()) == KnownSettings.Kind.PROMPT) {
                toPrompt.add(setting);
                notes.add(what + "; asking at startup");
            } else {
                notes.add(what + "; using the default " + setting.value(config));
            }
        }
        return toPrompt;
    }

    /** Parses with Gson's strict reader, which rejects raw control characters in strings. */
    private static JsonElement parseStrict(String text) throws IOException {
        JsonReader reader = new JsonReader(new StringReader(text));
        reader.setStrictness(Strictness.STRICT);
        JsonElement root = JsonParser.parseReader(reader);
        if (reader.peek() != JsonToken.END_DOCUMENT) {
            throw new JsonParseException("Trailing data after the settings object");
        }
        return root;
    }

    /**
     * Moves an unparseable {@code settings.json} to {@code settings.bad.json}, replacing an older
     * one, so it is never rewritten in place. Copies it if it can't be moved. If neither works, saves
     * are refused this run.
     */
    public synchronized SetAside setAside() {
        Path bad = configDir.resolve(SETTINGS_BAD_FILE);
        settingsBase = null;
        try {
            Files.move(settingsFile, bad, StandardCopyOption.REPLACE_EXISTING);
            return SetAside.RENAMED;
        } catch (IOException ignored) {
            // Try a copy.
        }
        try {
            Files.copy(settingsFile, bad, StandardCopyOption.REPLACE_EXISTING);
            return SetAside.COPIED;
        } catch (IOException e) {
            savesBlocked = SETTINGS_FILE + " couldn't be read or set aside at startup, so it isn't saved over.";
            return SetAside.FAILED;
        }
    }

    /**
     * Saves every known setting onto the tree last loaded or saved, keeping the settings this build
     * doesn't know, and writes the whole tree as strict JSON.
     */
    public synchronized void save(AppConfig config) throws IOException {
        if (savesBlocked != null) {
            throw new IOException(savesBlocked);
        }
        JsonObject out = settingsBase == null ? new JsonObject() : settingsBase.deepCopy();
        for (KnownSettings.Setting setting : known.all()) {
            setting.write(out, config);
        }
        SafeFile.write(settingsFile, SETTINGS_GSON.toJson(out) + "\n");
        settingsBase = out;
    }

    /**
     * Existing {@code buddies.json} order. A JSON array is read as callsigns with blank
     * names and rewritten as {@code CALLSIGN|Name|Note} lines. Empty if missing.
     * A read error is thrown, as for the frequencies: taken for an empty list, the next save would wipe the file.
     * A file saved as ANSI with an accent in it is enough for that.
     */
    public List<Buddy> loadBuddyList() throws IOException {
        List<Buddy> buddies = new ArrayList<>();
        if (!Files.isRegularFile(buddiesFile)) {
            return buddies;
        }
        String text = Files.readString(buddiesFile, StandardCharsets.UTF_8);
        String trimmed = text.trim();
        if (trimmed.startsWith("[")) {
            String body = trimmed.substring(1, trimmed.endsWith("]") ? trimmed.length() - 1 : trimmed.length());
            for (String part : body.split(",")) {
                String s = part.trim();
                if (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2) {
                    appendBuddy(buddies, s.substring(1, s.length() - 1), "", "");
                }
            }
            try {
                saveBuddyList(buddies);
            } catch (IOException ignored) {
                // Keep the in-memory list if the rewrite fails.
            }
        } else {
            for (String line : text.split("\\R")) {
                String s = line.trim();
                if (s.isEmpty() || s.startsWith("#")) {
                    continue;
                }
                // Lines from before there were notes have no second bar.
                String[] part = s.split("\\|", 3);
                appendBuddy(buddies, part[0], part.length > 1 ? part[1] : "", part.length > 2 ? part[2] : "");
            }
        }
        return buddies;
    }

    public void saveBuddyList(List<Buddy> buddies) throws IOException {
        List<Buddy> unique = new ArrayList<>();
        if (buddies != null) {
            for (Buddy buddy : buddies) {
                if (buddy != null) {
                    appendBuddy(unique, buddy.callsign(), buddy.name(), buddy.note());
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (Buddy buddy : unique) {
            sb.append(buddy.callsign()).append('|').append(buddy.name());
            if (!buddy.note().isEmpty()) {
                sb.append('|').append(buddy.note());
            }
            sb.append("\r\n");
        }
        SafeFile.write(buddiesFile, sb.toString());
    }

    private static void appendBuddy(List<Buddy> buddies, String rawCall, String rawName, String rawNote) {
        if (rawCall == null) {
            return;
        }
        String call = rawCall.trim().toUpperCase(Locale.ROOT).replace("|", "");
        if (call.isEmpty() || indexOfBuddy(buddies, call) >= 0) {
            return;
        }
        buddies.add(new Buddy(call, oneField(rawName), oneField(rawNote)));
    }

    /** Without what separates fields and lines. */
    private static String oneField(String raw) {
        return raw == null ? "" : raw.trim().replace("|", "").replace("\r", "").replace("\n", "");
    }

    private static int indexOfBuddy(List<Buddy> buddies, String call) {
        for (int i = 0; i < buddies.size(); i++) {
            if (call.equals(buddies.get(i).callsign())) {
                return i;
            }
        }
        return -1;
    }

    /** Creates {@code config/buddies.json} with defaults if the file is missing (CRLF endings). */
    public void ensureBuddiesFile() throws IOException {
        if (Files.isRegularFile(buddiesFile)) {
            return;
        }
        SafeFile.write(buddiesFile, DEFAULT_BUDDIES);
    }

    /**
     * Favorites from {@code frequencies.txt}, lowest first: {@code 14068.5|Name} lines, always in kHz.
     * Missing file → empty list. A read error is thrown, so a caller about to save can't mistake it
     * for an empty list and write over the file.
     */
    public List<SavedFrequency> loadFrequencies() throws IOException {
        List<SavedFrequency> saved = new ArrayList<>();
        if (!Files.exists(frequenciesFile)) {
            return saved;
        }
        for (String line : Files.readString(frequenciesFile, StandardCharsets.UTF_8).split("\\R")) {
            int bar = line.indexOf('|');
            Frequency frequency = Frequency.parse(bar < 0 ? line : line.substring(0, bar), FrequencyUnit.KHZ);
            if (frequency != null) {
                putFrequency(saved, new SavedFrequency(frequency, bar < 0 ? "" : line.substring(bar + 1)));
            }
        }
        return saved;
    }

    private void saveFrequencies(List<SavedFrequency> frequencies) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (SavedFrequency saved : frequencies) {
            sb.append(saved.frequency().digits(FrequencyUnit.KHZ)).append('|').append(saved.name()).append("\r\n");
        }
        SafeFile.write(frequenciesFile, sb.toString());
    }

    public void addFrequency(SavedFrequency entry) throws IOException {
        List<SavedFrequency> saved = loadFrequencies();
        putFrequency(saved, entry);
        saveFrequencies(saved);
    }

    public void removeFrequency(Frequency frequency) throws IOException {
        List<SavedFrequency> saved = loadFrequencies();
        if (saved.removeIf(entry -> entry.frequency().equals(frequency))) {
            saveFrequencies(saved);
        }
    }

    /** Adds {@code entry} in frequency order, replacing the one already saved for that frequency. */
    private static void putFrequency(List<SavedFrequency> list, SavedFrequency entry) {
        list.removeIf(saved -> saved.frequency().equals(entry.frequency()));
        list.add(entry);
        list.sort(Comparator.comparing(saved -> saved.frequency().khz()));
    }

    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r\n", "\\n")
                .replace("\n", "\\n")
                .replace("\r", "\\n");
    }
}

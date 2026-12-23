package com.pactorratt.alpha.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.pactorratt.alpha.logging.LoggingProgram;
import com.pactorratt.alpha.radio.Frequency;
import com.pactorratt.alpha.radio.FrequencyUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigStoreTest {

    @TempDir
    Path root;

    private Path settingsFile() {
        return root.resolve("config").resolve("settings.json");
    }

    private void writeSettings(String text) throws IOException {
        Files.createDirectories(settingsFile().getParent());
        Files.writeString(settingsFile(), text, StandardCharsets.UTF_8);
    }

    /** Every known setting at its default, as this build writes it. */
    private static JsonObject complete() {
        JsonObject settings = new JsonObject();
        AppConfig defaults = new AppConfig();
        for (KnownSettings.Setting setting : KnownSettings.ALL) {
            setting.write(settings, defaults);
        }
        return settings;
    }

    private ConfigStore.LoadResult read(JsonObject settings) throws IOException {
        writeSettings(settings.toString());
        return new ConfigStore(root).read();
    }

    private static List<String> keys(List<KnownSettings.Setting> settings) {
        return settings.stream().map(KnownSettings.Setting::key).toList();
    }

    private static JsonElement parseStrictly(String text) throws IOException {
        JsonReader reader = new JsonReader(new StringReader(text));
        reader.setStrictness(Strictness.STRICT);
        return JsonParser.parseReader(reader);
    }

    @Test
    void noFileTakesEveryDefaultWithoutAsking() {
        ConfigStore.LoadResult loaded = new ConfigStore(root).read();
        assertEquals(ConfigStore.LoadState.NO_FILE, loaded.state());
        assertTrue(loaded.toPrompt().isEmpty());
        assertEquals("", loaded.config().getCallsign());
        assertEquals(AppConfig.DEFAULT_BAUD_RATE, loaded.config().getBaudRate());
    }

    @Test
    void completeFileWithDefaultValuesNeverPrompts() throws IOException {
        ConfigStore.LoadResult loaded = read(complete());
        assertEquals(ConfigStore.LoadState.LOADED, loaded.state());
        assertTrue(loaded.toPrompt().isEmpty(), () -> "prompted for " + keys(loaded.toPrompt()));
        assertTrue(loaded.notes().isEmpty(), () -> "notes " + loaded.notes());
        assertTrue(loaded.strict());
    }

    /** The old hand-written writer escaped only backslash, quote, and line breaks: tabs went out raw. */
    @Test
    void rawTabFromOldWriterLoadsLenientlyAndSavesAsStrictJson() throws IOException {
        String old = "{\n"
                + "  \"callsign\": \"kj7rbs\",\n"
                + "  \"comPort\": \"COM3\",\n"
                + "  \"baudRate\": 9600,\n"
                + "  \"cannedCqText\": \"CQ\tCQ\\nDE KJ7RBS\",\n"
                + "  \"windowFec\": \"\"\n"
                + "}\n";
        writeSettings(old);
        assertThrows(Exception.class, () -> parseStrictly(old), "a strict parse rejects the raw tab");

        ConfigStore store = new ConfigStore(root);
        ConfigStore.LoadResult loaded = store.read();
        assertEquals(ConfigStore.LoadState.LOADED, loaded.state());
        assertFalse(loaded.strict());
        assertEquals("KJ7RBS", loaded.config().getCallsign());
        assertEquals("CQ\tCQ\nDE KJ7RBS", loaded.config().getCannedCqText());

        store.save(loaded.config());
        String saved = Files.readString(settingsFile(), StandardCharsets.UTF_8);
        assertTrue(saved.contains("CQ\\tCQ\\nDE KJ7RBS"), saved);
        assertFalse(saved.contains("\t"), "no raw tab left");
        JsonObject strict = parseStrictly(saved).getAsJsonObject();
        assertEquals("KJ7RBS", strict.get("callsign").getAsString());

        ConfigStore.LoadResult again = new ConfigStore(root).read();
        assertTrue(again.strict());
        assertEquals("CQ\tCQ\nDE KJ7RBS", again.config().getCannedCqText());
    }

    @Test
    void unknownSettingsSurviveASaveWithTheirTypes() throws IOException {
        JsonObject settings = complete();
        JsonObject nested = JsonParser.parseString("{\"a\": [1, 2, {\"b\": null}], \"c\": true}").getAsJsonObject();
        JsonElement array = JsonParser.parseString("[1, \"x\", 2.5]");
        settings.add("futureObject", nested);
        settings.add("futureArray", array);
        settings.addProperty("futureNumber", 1.5);
        settings.add("futureNull", com.google.gson.JsonNull.INSTANCE);

        writeSettings(settings.toString());
        ConfigStore store = new ConfigStore(root);
        ConfigStore.LoadResult loaded = store.read();
        loaded.config().setCallsign("n0call");
        store.save(loaded.config());

        JsonObject saved = parseStrictly(Files.readString(settingsFile(), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(nested, saved.get("futureObject"));
        assertEquals(array, saved.get("futureArray"));
        assertEquals(new JsonPrimitive(1.5), saved.get("futureNumber"));
        assertTrue(saved.has("futureNull"));
        assertEquals("N0CALL", saved.get("callsign").getAsString());
    }

    @Test
    void absentAndNullAreMissingButEmptyStringIsAValue() throws IOException {
        JsonObject settings = complete();
        settings.addProperty("callsign", "");
        settings.add("comPort", com.google.gson.JsonNull.INSTANCE);
        settings.remove("wrapColumns");
        settings.remove("textSize");
        ConfigStore.LoadResult loaded = read(settings);
        assertEquals(List.of("comPort", "wrapColumns"), keys(loaded.toPrompt()));
        assertTrue(loaded.notes().stream().anyMatch(n -> n.contains("textSize is missing")), () -> "" + loaded.notes());
        assertEquals(AppConfig.DEFAULT_TEXT_SIZE, loaded.config().getTextSize());
    }

    @Test
    void unreadableValuesPromptOrFallBackByMark() throws IOException {
        JsonObject settings = complete();
        settings.addProperty("callsign", 123);               // not a string
        settings.addProperty("baudRate", "9600");            // string, not a number
        settings.addProperty("listenOnStart", "yes");        // not a boolean
        settings.addProperty("wrapColumns", 80.5);           // not a whole number
        settings.addProperty("commitMode", "FAST");          // unknown enum name
        settings.addProperty("parity", "MARK");              // unknown choice
        settings.addProperty("dataBits", 4_000_000_000L);    // out of int range
        settings.addProperty("textSize", "big");             // silent
        settings.addProperty("outgoingText", "#GGGGGG");     // silent, bad colour
        ConfigStore.LoadResult loaded = read(settings);

        assertEquals(List.of("callsign", "baudRate", "dataBits", "parity", "commitMode", "listenOnStart", "wrapColumns"),
                keys(loaded.toPrompt()));
        AppConfig config = loaded.config();
        assertEquals(AppConfig.DEFAULT_BAUD_RATE, config.getBaudRate());
        assertEquals(CommitMode.LINE, config.getCommitMode());
        assertEquals(AppConfig.DEFAULT_TEXT_SIZE, config.getTextSize());
        assertEquals(AppConfig.DEFAULT_OUTGOING_TEXT, config.getOutgoingText());
        assertTrue(loaded.notes().stream().anyMatch(n -> n.contains("textSize is unreadable")));
        assertTrue(loaded.notes().stream().anyMatch(n -> n.contains("outgoingText is unreadable")));
    }

    /** As in every file written before there was a choice of modem. */
    @Test
    void missingModemIsThePk232WithoutAsking() throws IOException {
        JsonObject settings = complete();
        settings.remove("modem");
        ConfigStore.LoadResult loaded = read(settings);
        assertTrue(loaded.toPrompt().isEmpty(), () -> "prompted for " + keys(loaded.toPrompt()));
        assertEquals("pk232", loaded.config().getModem());
    }

    /** As after rolling back from a build that had another modem. A guess would send it PK-232 commands. */
    @Test
    void unknownModemIsAskedForAndNeverGuessed() throws IOException {
        for (JsonPrimitive other : List.of(new JsonPrimitive("someday"), new JsonPrimitive(""),
                new JsonPrimitive(232))) {
            JsonObject settings = complete();
            settings.add("modem", other);
            assertEquals(List.of("modem"), keys(read(settings).toPrompt()), () -> "for " + other);
        }
    }

    @Test
    void clampsAndWholeDecimalsAreReadable() throws IOException {
        JsonObject settings = complete();
        settings.addProperty("cqRepeat", 0);
        settings.addProperty("textSize", 3);
        settings.addProperty("wrapColumns", 72.0);
        settings.addProperty("callsign", "  kj7rbs ");
        ConfigStore.LoadResult loaded = read(settings);
        assertTrue(loaded.toPrompt().isEmpty(), () -> "prompted for " + keys(loaded.toPrompt()));
        assertEquals(1, loaded.config().getCqRepeat());
        assertEquals(AppConfig.MIN_TEXT_SIZE, loaded.config().getTextSize());
        assertEquals(72, loaded.config().getWrapColumns());
        assertEquals("KJ7RBS", loaded.config().getCallsign());
    }

    @Test
    void xmitEnableOnLaunchDefaultsOffWithoutAskingAndIsSaved() throws IOException {
        JsonObject settings = complete();
        settings.remove("xmitEnableOnLaunch");
        writeSettings(settings.toString());
        ConfigStore store = new ConfigStore(root);
        ConfigStore.LoadResult loaded = store.read();
        assertFalse(loaded.config().isXmitEnableOnLaunch());
        assertTrue(loaded.toPrompt().isEmpty(), () -> "prompted for " + keys(loaded.toPrompt()));

        loaded.config().setXmitEnableOnLaunch(true);
        store.save(loaded.config());
        assertTrue(new ConfigStore(root).read().config().isXmitEnableOnLaunch());
    }

    private static Frequency khz(String khz) {
        return Frequency.ofKhz(new BigDecimal(khz));
    }

    @Test
    void frequencyIsKeptInKhzWhateverTheUnit() throws IOException {
        ConfigStore store = new ConfigStore(root);
        AppConfig config = store.read().config();
        assertNull(config.getFrequency());
        assertEquals(FrequencyUnit.KHZ, config.getFrequencyUnit());

        for (String number : List.of("14068.5", "14000", "7200.05", "500000")) {
            config.setFrequency(khz(number));
            config.setFrequencyUnit(FrequencyUnit.MHZ);
            store.save(config);
            String saved = Files.readString(settingsFile(), StandardCharsets.UTF_8);
            assertTrue(saved.contains("\"frequencyKhz\": " + number + ","), saved);
            ConfigStore.LoadResult loaded = new ConfigStore(root).read();
            assertEquals(khz(number), loaded.config().getFrequency());
            assertEquals(FrequencyUnit.MHZ, loaded.config().getFrequencyUnit());
        }
    }

    @Test
    void badFrequencySettingsFallBackWithoutAsking() throws IOException {
        for (JsonElement bad : List.of(new JsonPrimitive("14068.5"), new JsonPrimitive(14.0685),
                new JsonPrimitive(-14000), new JsonPrimitive(new BigDecimal("1e999999")))) {
            JsonObject settings = complete();
            settings.add("frequencyKhz", bad);
            settings.addProperty("frequencyUnit", "GHz");
            ConfigStore.LoadResult loaded = read(settings);
            assertTrue(loaded.toPrompt().isEmpty(), () -> "prompted for " + keys(loaded.toPrompt()));
            assertNull(loaded.config().getFrequency(), () -> "accepted " + bad);
            assertEquals(FrequencyUnit.KHZ, loaded.config().getFrequencyUnit());
            assertTrue(loaded.notes().stream().anyMatch(n -> n.contains("frequencyKhz is unreadable")));
        }
    }

    @Test
    void loggingProgramDefaultsToNoneWithoutAskingAndIsSaved() throws IOException {
        JsonObject settings = complete();
        settings.remove("loggingProgram");
        settings.remove("logPower");
        ConfigStore.LoadResult loaded = read(settings);
        assertEquals(LoggingProgram.NONE, loaded.config().getLoggingProgram());
        assertTrue(loaded.toPrompt().isEmpty(), () -> "prompted for " + keys(loaded.toPrompt()));

        loaded.config().setLoggingProgram(LoggingProgram.DXKEEPER);
        loaded.config().setLogPower("50");
        new ConfigStore(root).save(loaded.config());
        AppConfig saved = new ConfigStore(root).read().config();
        assertEquals(LoggingProgram.DXKEEPER, saved.getLoggingProgram());
        assertEquals("50", saved.getLogPower());

        settings = complete();
        settings.addProperty("loggingProgram", "a later program");
        assertEquals(LoggingProgram.NONE, read(settings).config().getLoggingProgram());
    }

    @Test
    void favoriteFrequenciesAreSortedNamedAndRemoved() throws IOException {
        ConfigStore store = new ConfigStore(root);
        assertTrue(store.loadFrequencies().isEmpty());
        store.addFrequency(new SavedFrequency(khz("14068.5"), " PACTOR calling "));
        store.addFrequency(new SavedFrequency(khz("7100"), ""));
        store.addFrequency(new SavedFrequency(khz("14068.5"), "Renamed"));
        assertEquals("7100|\r\n14068.5|Renamed\r\n", Files.readString(store.frequenciesFile(), StandardCharsets.UTF_8));
        assertEquals(List.of(new SavedFrequency(khz("7100"), ""), new SavedFrequency(khz("14068.5"), "Renamed")),
                store.loadFrequencies());

        store.removeFrequency(khz("7100"));
        assertEquals(List.of(new SavedFrequency(khz("14068.5"), "Renamed")), store.loadFrequencies());
    }

    /** A list that can't be read must not be taken for an empty one and written over. */
    @Test
    void unreadableFavoritesAreNotOverwritten() throws IOException {
        ConfigStore store = new ConfigStore(root);
        Files.createDirectories(store.configDir());
        byte[] notUtf8 = {'7', '1', '0', '0', '|', (byte) 0xFF, '\n'};
        Files.write(store.frequenciesFile(), notUtf8);
        assertThrows(IOException.class, () -> store.addFrequency(new SavedFrequency(khz("14000"), "")));
        assertEquals(notUtf8.length, Files.size(store.frequenciesFile()));
    }

    @Test
    void displayStartupAliasIsReadAndReplacedOnSave() throws IOException {
        JsonObject settings = complete();
        settings.remove("Display Startup");
        settings.addProperty("displayStartup", true);
        writeSettings(settings.toString());
        ConfigStore store = new ConfigStore(root);
        ConfigStore.LoadResult loaded = store.read();
        assertTrue(loaded.config().isDisplayStartup());
        assertTrue(loaded.notes().isEmpty(), () -> "" + loaded.notes());

        store.save(loaded.config());
        JsonObject saved = parseStrictly(Files.readString(settingsFile(), StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(saved.get("Display Startup").getAsBoolean());
        assertFalse(saved.has("displayStartup"));
    }

    @Test
    void unparseableFilesAreSetAsideNotRewritten() throws IOException {
        for (String text : List.of("{{{", "", "[1, 2]", "\"callsign\"", "{\"callsign\": \"A\"} trailing")) {
            writeSettings(text);
            ConfigStore store = new ConfigStore(root);
            assertEquals(ConfigStore.LoadState.UNPARSEABLE, store.read().state(), () -> "for " + text);
        }
        writeSettings("{{{");
        ConfigStore store = new ConfigStore(root);
        store.read();
        assertEquals(ConfigStore.SetAside.RENAMED, store.setAside());
        assertFalse(Files.exists(settingsFile()));
        assertEquals("{{{", Files.readString(settingsFile().resolveSibling("settings.bad.json")));

        store.save(new AppConfig());
        assertEquals(ConfigStore.LoadState.LOADED, new ConfigStore(root).read().state());
    }

    @Test
    void byteOrderMarkLoadsAndIsRewritten() throws IOException {
        writeSettings("﻿" + complete());
        ConfigStore.LoadResult loaded = new ConfigStore(root).read();
        assertEquals(ConfigStore.LoadState.LOADED, loaded.state());
        assertFalse(loaded.strict());
        assertTrue(loaded.toPrompt().isEmpty());
    }

    @Test
    void newFileListsKnownSettingsInTableOrder() throws IOException {
        new ConfigStore(root).save(new AppConfig());
        JsonObject saved = parseStrictly(Files.readString(settingsFile(), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(KnownSettings.ALL.stream().map(KnownSettings.Setting::key).toList(),
                List.copyOf(saved.keySet()));
        assertNull(saved.get("displayStartup"));
    }
}

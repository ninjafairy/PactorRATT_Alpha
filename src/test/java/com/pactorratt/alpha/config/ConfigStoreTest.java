package com.pactorratt.alpha.config;

import com.pactorratt.alpha.modem.FakeModem;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigStoreTest {

    private static final ModemDrivers MODEMS = ModemDrivers.builtIn(() -> null);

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
        for (KnownSettings.Setting setting : new KnownSettings(MODEMS).all()) {
            setting.write(settings, defaults);
        }
        return settings;
    }

    private ConfigStore.LoadResult read(JsonObject settings) throws IOException {
        writeSettings(settings.toString());
        return new ConfigStore(root, MODEMS).read();
    }

    private static OptionValues pk232(ConfigStore.LoadResult loaded) {
        return loaded.config().modemOptions(Pk232Modem.ID);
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
        ConfigStore.LoadResult loaded = new ConfigStore(root, MODEMS).read();
        assertEquals(ConfigStore.LoadState.NO_FILE, loaded.state());
        assertTrue(loaded.toPrompt().isEmpty());
        assertEquals("", loaded.config().getCallsign());
        assertEquals(9600, pk232(loaded).get(Pk232Modem.PORT.baud));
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

        ConfigStore store = new ConfigStore(root, MODEMS);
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

        ConfigStore.LoadResult again = new ConfigStore(root, MODEMS).read();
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
        ConfigStore store = new ConfigStore(root, MODEMS);
        ConfigStore.LoadResult loaded = store.read();
        loaded.config().setPactorCallsign("n0call");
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
        settings.addProperty("callsign", 123);               // silent, not a string: asked for in a window of its own
        settings.addProperty("baudRate", "9600");            // string, not a number
        settings.addProperty("listenOnStart", "yes");        // not a boolean
        settings.addProperty("wrapColumns", 80.5);           // not a whole number
        settings.addProperty("commitMode", "FAST");          // unknown enum name
        settings.addProperty("parity", "MARK");              // unknown choice
        settings.addProperty("dataBits", 4_000_000_000L);    // out of int range
        settings.addProperty("textSize", "big");             // silent
        settings.addProperty("outgoingText", "#GGGGGG");     // silent, bad colour
        ConfigStore.LoadResult loaded = read(settings);

        assertEquals(List.of("listenOnStart", "commitMode", "baudRate", "dataBits", "parity", "wrapColumns"),
                keys(loaded.toPrompt()));
        AppConfig config = loaded.config();
        assertEquals(9600, pk232(loaded).get(Pk232Modem.PORT.baud));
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

    // ---- the two callsigns

    /** A PK-900 with one for each radio port keeps both. A PK-232 can't have that, and nothing but Pactor can have /P. */
    @ParameterizedTest
    @CsvSource({"KJ7RBS, pk232, KJ7RBS, KJ7RBS", "KJ7RBS-7, pk232, KJ7RBS-7, KJ7RBS", "AA6DW/AA6DW, pk232, AA6DW, AA6DW",
            "AA6DW/AA6DW, pk900, AA6DW/AA6DW, AA6DW", "AA6DW/AA6DW-1, pk900, AA6DW/AA6DW-1, AA6DW",
            "N7ML/P, pk900, N7ML, N7ML/P", "ZL/K6RFK, pk232, K6RFK, ZL/K6RFK", "AA6DW/AA6DW, ptc2e, AA6DW/AA6DW, AA6DW",
            "N7ML/P, dxp38, N7ML, N7ML/P", "WX2BBB/QRP, pk232, WX2BBB, WX2BBB/QRP"})
    void theCallsignOfAnOlderFileBecomesTwo(String old, String modem, String callsign, String pactor) throws IOException {
        JsonObject settings = complete();
        settings.remove("packetCallsign");
        settings.addProperty("callsign", old);
        settings.addProperty("modem", modem);
        ConfigStore.LoadResult loaded = read(settings);
        assertEquals(new OwnCalls(callsign, pactor), loaded.config().ownCalls());
        assertTrue(loaded.notes().contains("The callsign was " + old + ". Now Callsign is " + callsign + " and Pactor Callsign "
                + pactor), () -> "" + loaded.notes());
        // Whatever becomes of the other one later, this one stays.
        ConfigStore store = new ConfigStore(root, MODEMS);
        loaded.config().setCallsign("N0CALL");
        store.save(loaded.config());
        assertEquals(new OwnCalls("N0CALL", pactor), new ConfigStore(root, MODEMS).read().config().ownCalls());
    }

    /** Startup asks for it then, because {@link AppConfig#getPactorCallsign} is empty. */
    @Test
    void withoutACallsignThereIsNoPactorCallsignEither() throws IOException {
        JsonObject settings = complete();
        settings.remove("packetCallsign");
        assertEquals(new OwnCalls("", ""), read(settings).config().ownCalls());
        // Taken out by hand: what the file has counts.
        settings.addProperty("packetCallsign", "N0AAA");
        assertEquals(new OwnCalls("N0AAA", ""), read(settings).config().ownCalls());
        settings.addProperty("packetCallsign", 7);
        settings.addProperty("callsign", "N0AAA");
        assertEquals(new OwnCalls("N0AAA", "N0AAA"), read(settings).config().ownCalls());
    }

    /** Versions up to 0.0.122 only read {@code callsign}, and send it in Pactor. The user can go back to one. */
    @Test
    void anOlderVersionHasThePactorCallsign() throws IOException {
        ConfigStore store = new ConfigStore(root, MODEMS);
        AppConfig config = store.read().config();
        config.setCallsign("KJ7RBS-7");
        config.setPactorCallsign("KJ7RBS");
        store.save(config);
        JsonObject saved = parseStrictly(Files.readString(settingsFile(), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("KJ7RBS", saved.get("callsign").getAsString());
        assertEquals("KJ7RBS-7", saved.get("packetCallsign").getAsString());
        // It keeps what it doesn't know. What the user changed there is what goes on the air here too.
        saved.addProperty("callsign", "N0CALL");
        assertEquals(new OwnCalls("KJ7RBS-7", "N0CALL"), read(saved).config().ownCalls());
        // Without a Callsign, there is none from the older version either.
        saved.addProperty("packetCallsign", "");
        assertEquals(new OwnCalls("", "N0CALL"), read(saved).config().ownCalls());
    }

    // ---- a second modem

    private final FakeModem other = FakeModem.able("other");
    private final ModemDrivers two = new ModemDrivers(List.of(new Pk232Modem(), other), () -> null);

    /** Builds up to 0.0.120 read the PK-232's port from where it is, so no other modem's may be there. */
    @Test
    void anotherModemsOptionsAreKeptApartFromThePk232s() throws IOException {
        ConfigStore store = new ConfigStore(root, two);
        AppConfig config = store.read().config();
        config.modemOptions(Pk232Modem.ID).set(Pk232Modem.PORT.port, "COM3");
        store.save(config);
        assertFalse(savedSettings().has("other"), "not written before it is set up");

        config.setModem("other");
        config.modemOptions("other").set(FakeModem.ADDRESS, "10.0.0.5");
        config.modemOptions("other").set(FakeModem.LOUD, true);
        store.save(config);
        JsonObject saved = savedSettings();
        assertEquals("COM3", saved.get("comPort").getAsString());
        assertFalse(saved.has("address"));
        assertEquals(JsonParser.parseString("{\"address\": \"10.0.0.5\", \"loud\": true, "
                + "\"fecCustom\": \"\", \"cqFec\": \"\", \"cqFecCustom\": \"\"}"), saved.get("other"));

        ConfigStore.LoadResult again = new ConfigStore(root, two).read();
        assertTrue(again.toPrompt().isEmpty(), () -> "prompted for " + keys(again.toPrompt()));
        assertEquals("10.0.0.5", again.config().modemOptions("other").get(FakeModem.ADDRESS));
        assertEquals("COM3", pk232(again).get(Pk232Modem.PORT.port));
    }

    @Test
    void onlyTheSelectedModemsOptionsAreAskedFor() throws IOException {
        JsonObject settings = complete();
        writeSettings(settings.toString());
        assertTrue(new ConfigStore(root, two).read().toPrompt().isEmpty());

        settings.addProperty("modem", "other");
        settings.remove("comPort");
        writeSettings(settings.toString());
        ConfigStore.LoadResult loaded = new ConfigStore(root, two).read();
        assertEquals(List.of("address"), keys(loaded.toPrompt()));
        assertEquals(List.of("comPort"), keys(loaded.optionsToPrompt().get(Pk232Modem.ID)));

        // An unknown setting inside a modem's own object is kept too.
        settings.add("other", JsonParser.parseString("{\"address\": \"here\", \"later\": 1}"));
        writeSettings(settings.toString());
        ConfigStore store = new ConfigStore(root, two);
        store.save(store.read().config());
        assertEquals(1, savedSettings().getAsJsonObject("other").get("later").getAsInt());
    }

    private JsonObject savedSettings() throws IOException {
        return parseStrictly(Files.readString(settingsFile(), StandardCharsets.UTF_8)).getAsJsonObject();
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
        assertEquals(72, pk232(loaded).get(Pk232Modem.WRAP_COLUMNS));
        assertEquals("KJ7RBS", loaded.config().getPactorCallsign());
    }

    @Test
    void xmitEnableOnLaunchDefaultsOffWithoutAskingAndIsSaved() throws IOException {
        JsonObject settings = complete();
        settings.remove("xmitEnableOnLaunch");
        writeSettings(settings.toString());
        ConfigStore store = new ConfigStore(root, MODEMS);
        ConfigStore.LoadResult loaded = store.read();
        assertFalse(pk232(loaded).get(Pk232Modem.XMIT_ENABLE_ON_LAUNCH));
        assertTrue(loaded.toPrompt().isEmpty(), () -> "prompted for " + keys(loaded.toPrompt()));

        pk232(loaded).set(Pk232Modem.XMIT_ENABLE_ON_LAUNCH, true);
        store.save(loaded.config());
        assertTrue(pk232(new ConfigStore(root, MODEMS).read()).get(Pk232Modem.XMIT_ENABLE_ON_LAUNCH));
    }

    private static Frequency khz(String khz) {
        return Frequency.ofKhz(new BigDecimal(khz));
    }

    @Test
    void frequencyIsKeptInKhzWhateverTheUnit() throws IOException {
        ConfigStore store = new ConfigStore(root, MODEMS);
        AppConfig config = store.read().config();
        assertNull(config.getFrequency());
        assertEquals(FrequencyUnit.KHZ, config.getFrequencyUnit());

        for (String number : List.of("14068.5", "14000", "7200.05", "500000")) {
            config.setFrequency(khz(number));
            config.setFrequencyUnit(FrequencyUnit.MHZ);
            store.save(config);
            String saved = Files.readString(settingsFile(), StandardCharsets.UTF_8);
            assertTrue(saved.contains("\"frequencyKhz\": " + number + ","), saved);
            ConfigStore.LoadResult loaded = new ConfigStore(root, MODEMS).read();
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
        new ConfigStore(root, MODEMS).save(loaded.config());
        AppConfig saved = new ConfigStore(root, MODEMS).read().config();
        assertEquals(LoggingProgram.DXKEEPER, saved.getLoggingProgram());
        assertEquals("50", saved.getLogPower());

        settings = complete();
        settings.addProperty("loggingProgram", "a later program");
        assertEquals(LoggingProgram.NONE, read(settings).config().getLoggingProgram());
    }

    @Test
    void onAirReportsAreOffWithoutAskingAndAreSaved() throws IOException {
        JsonObject settings = complete();
        for (String key : List.of("onAirReports", "gridSquare", "onAirStatus", "stationId")) {
            assertTrue(settings.has(key), key);
            settings.remove(key);
        }
        ConfigStore.LoadResult loaded = read(settings);
        assertTrue(loaded.toPrompt().isEmpty(), () -> "prompted for " + keys(loaded.toPrompt()));
        assertFalse(loaded.config().isOnAirReports());
        assertEquals("", loaded.config().getGridSquare());
        assertEquals("", loaded.config().getOnAirStatus());
        assertEquals("", loaded.config().getStationId());

        loaded.config().setOnAirReports(true);
        loaded.config().setGridSquare("DN22rn");
        loaded.config().setOnAirStatus("100W, dipole");
        loaded.config().setStationId("7qK2m9Xa");
        new ConfigStore(root, MODEMS).save(loaded.config());
        AppConfig saved = new ConfigStore(root, MODEMS).read().config();
        assertTrue(saved.isOnAirReports());
        assertEquals("DN22rn", saved.getGridSquare());
        assertEquals("100W, dipole", saved.getOnAirStatus());
        assertEquals("7qK2m9Xa", saved.getStationId());

        settings = complete();
        settings.addProperty("onAirReports", "yes");
        assertFalse(read(settings).config().isOnAirReports());
    }

    @Test
    void favoriteFrequenciesAreSortedNamedAndRemoved() throws IOException {
        ConfigStore store = new ConfigStore(root, MODEMS);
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
        ConfigStore store = new ConfigStore(root, MODEMS);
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
        ConfigStore store = new ConfigStore(root, MODEMS);
        ConfigStore.LoadResult loaded = store.read();
        assertTrue(pk232(loaded).get(Pk232Modem.DISPLAY_STARTUP));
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
            ConfigStore store = new ConfigStore(root, MODEMS);
            assertEquals(ConfigStore.LoadState.UNPARSEABLE, store.read().state(), () -> "for " + text);
        }
        writeSettings("{{{");
        ConfigStore store = new ConfigStore(root, MODEMS);
        store.read();
        assertEquals(ConfigStore.SetAside.RENAMED, store.setAside());
        assertFalse(Files.exists(settingsFile()));
        assertEquals("{{{", Files.readString(settingsFile().resolveSibling("settings.bad.json")));

        store.save(new AppConfig());
        assertEquals(ConfigStore.LoadState.LOADED, new ConfigStore(root, MODEMS).read().state());
    }

    @Test
    void byteOrderMarkLoadsAndIsRewritten() throws IOException {
        writeSettings("﻿" + complete());
        ConfigStore.LoadResult loaded = new ConfigStore(root, MODEMS).read();
        assertEquals(ConfigStore.LoadState.LOADED, loaded.state());
        assertFalse(loaded.strict());
        assertTrue(loaded.toPrompt().isEmpty());
    }

    @Test
    void newFileListsKnownSettingsInTableOrder() throws IOException {
        new ConfigStore(root, MODEMS).save(new AppConfig());
        JsonObject saved = parseStrictly(Files.readString(settingsFile(), StandardCharsets.UTF_8)).getAsJsonObject();
        KnownSettings known = new KnownSettings(MODEMS);
        // Only the selected modem's. The others have none yet.
        assertEquals(Stream.concat(known.program().stream(), known.options(ModemDrivers.DEFAULT_ID).stream())
                .map(KnownSettings.Setting::key).toList(), List.copyOf(saved.keySet()));
        assertNull(saved.get("displayStartup"));
    }

    @Test
    void buddiesKeepTheirNotes() throws IOException {
        ConfigStore store = new ConfigStore(root, MODEMS);
        Files.createDirectories(store.buddiesFile().getParent());
        // The first two are from before there were notes.
        Files.writeString(store.buddiesFile(), "N0CALL|\r\nkj7rbs|Jadon\r\nN7ML|Bob|QSL | by mail\r\nW1AW||Bulletins\r\n");
        List<Buddy> buddies = store.loadBuddyList();
        assertEquals(List.of("", "", "QSL  by mail", "Bulletins"), buddies.stream().map(Buddy::note).toList());
        assertEquals(List.of("", "Jadon", "Bob", ""), buddies.stream().map(Buddy::name).toList());
        store.saveBuddyList(buddies);
        assertEquals("N0CALL|\r\nKJ7RBS|Jadon\r\nN7ML|Bob|QSL  by mail\r\nW1AW||Bulletins\r\n",
                Files.readString(store.buddiesFile()));
    }

    /** Saved as ANSI in an editor. Taken for an empty list, the next buddy would have wiped it. */
    @Test
    void aBuddyListThatCannotBeReadIsNotTakenForAnEmptyOne() throws IOException {
        ConfigStore store = new ConfigStore(root, MODEMS);
        Files.createDirectories(store.buddiesFile().getParent());
        byte[] ansi = "N7ML|Ren\u00e9\r\nW1AW|\r\n".getBytes(StandardCharsets.ISO_8859_1);
        Files.write(store.buddiesFile(), ansi);
        assertThrows(IOException.class, store::loadBuddyList);
        assertArrayEquals(ansi, Files.readAllBytes(store.buddiesFile()));
    }

    /** Whatever goes wrong while saving, the old file is still whole, and nothing is left behind. */
    @Test
    void aFailedSaveLeavesTheOldFile() throws IOException {
        Path file = root.resolve("folder").resolve("list.txt");
        SafeFile.write(file, "old");
        SafeFile.write(file, "new \u00e9");
        assertEquals("new \u00e9", Files.readString(file));
        Path folder = root.resolve("folder").resolve("taken");
        Files.createDirectories(folder.resolve("inside"));
        assertThrows(IOException.class, () -> SafeFile.write(folder, "text"));
        assertTrue(Files.isDirectory(folder.resolve("inside")));
        try (Stream<Path> files = Files.list(root.resolve("folder"))) {
            assertEquals(List.of("list.txt", "taken"), files.map(f -> f.getFileName().toString()).sorted().toList());
        }
    }

    @Test
    void theBuddyNameWidthStaysInItsRange() throws IOException {
        JsonObject settings = complete();
        assertEquals(16, read(settings).config().getBuddyNameWidth());
        settings.addProperty("buddyNameWidth", 3);
        assertEquals(5, read(settings).config().getBuddyNameWidth());
        settings.addProperty("buddyNameWidth", 90);
        assertEquals(40, read(settings).config().getBuddyNameWidth());
    }
}

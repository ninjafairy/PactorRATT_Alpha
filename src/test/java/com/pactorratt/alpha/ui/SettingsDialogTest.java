package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.CommitMode;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.config.KnownSettings;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.radio.FrequencyUnit;
import com.pactorratt.alpha.ui.SettingsDialog.Page;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** The settings window: where things are, and what Save and Cancel do. */
class SettingsDialogTest {

    private static final ModemDrivers MODEMS = ModemDrivers.builtIn(() -> null);
    /** A laptop with 768 lines has room for this much beside the taskbar. */
    private static final int HIGHEST = 700;
    /** Asked with words of their own: the CQ has an editor, and for the modem there is a sentence. */
    private static final Set<String> OWN_WORDS = Set.of("cannedCqText", "cqRepeat", "cannedCqFooter", "modem");

    @TempDir
    Path folder;
    private final AppConfig config = new AppConfig();
    private AppController app;
    private SettingsDialog window;

    @BeforeEach
    void needsAScreen() {
        assumeFalse(GraphicsEnvironment.isHeadless());
        config.setPactorCallsign("N0AAA");
        app = new AppController(folder, new ConfigStore(folder, MODEMS), config, MODEMS);
    }

    @AfterEach
    void close() throws Exception {
        if (app != null) {
            onScreen(() -> {
                window.dispose();
                app.shutdown();
                return null;
            });
        }
    }

    private void make(Page page) throws Exception {
        window = onScreen(() -> new SettingsDialog(null, app, page));
    }

    private static <T> T onScreen(Callable<T> what) throws Exception {
        FutureTask<T> task = new FutureTask<>(what);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static <T extends Component> Stream<T> all(Container in, Class<T> kind) {
        return Stream.of(in.getComponents()).flatMap(c -> Stream.concat(kind.isInstance(c) ? Stream.of(kind.cast(c)) : Stream.empty(),
                c instanceof Container inner ? all(inner, kind) : Stream.empty()));
    }

    private static List<String> texts(Container in) {
        return Stream.concat(all(in, JLabel.class).map(JLabel::getText), all(in, AbstractButton.class).map(AbstractButton::getText))
                .toList();
    }

    private void click(String button) {
        all(window, AbstractButton.class).filter(b -> button.equals(b.getText())).findFirst().orElseThrow().doClick(0);
    }

    private Component behind(String label) {
        return all(window, JLabel.class).filter(l -> label.equals(l.getText())).findFirst().orElseThrow().getLabelFor();
    }

    /** So that the question at startup and this window never have different words for one setting. */
    @Test
    void whatIsAskedForIsWhereTheQuestionSays() throws Exception {
        make(Page.CHAT);
        JTabbedPane pages = all(window, JTabbedPane.class).findFirst().orElseThrow();
        assertEquals("Chat", pages.getTitleAt(pages.getSelectedIndex()));
        int asked = 0;
        for (KnownSettings.Setting setting : new KnownSettings(MODEMS).program()) {
            KnownSettings.Name name = setting.name();
            if (name == null || OWN_WORDS.contains(setting.key())) {
                continue;
            }
            int page = pages.indexOfTab(name.page());
            assertTrue(page >= 0, setting.key() + ": there is no page " + name.page());
            List<String> there = texts((Container) pages.getComponentAt(page));
            assertTrue(there.contains(name.label()), setting.key() + ": no " + name.label() + " in " + there);
            assertTrue(name.beside().isEmpty() || there.contains(name.beside()), setting.key() + ": no " + name.beside() + " in " + there);
            asked++;
        }
        assertEquals(8, asked);
    }

    @Test
    void saveKeepsWhatIsOnEveryPage() throws Exception {
        make(Page.MODEM);
        onScreen(() -> {
            click("Close older ARQ windows");
            click("Starts a new line, and Send sends all of it");
            ((JTextField) behind("Changeover")).setText("BTU");
            click("MHz");
            click("Save");
            return null;
        });
        for (AppConfig kept : List.of(config, new ConfigStore(folder, MODEMS).read().config())) {
            assertNotEquals(new AppConfig().isOnlyOneArqWindow(), kept.isOnlyOneArqWindow());
            assertEquals(CommitMode.MESSAGE, kept.getCommitMode());
            assertEquals("BTU", kept.getCannedHandoverText());
            assertEquals(FrequencyUnit.MHZ, kept.getFrequencyUnit());
        }
    }

    /** The text size too, which shows in the open windows while it is being picked. */
    @Test
    void cancelKeepsWhatWasThere() throws Exception {
        int size = config.getTextSize();
        make(Page.APPEARANCE);
        onScreen(() -> {
            ((JSpinner) behind("Text size")).setValue(size + 4);
            assertEquals(size + 4, config.getTextSize());
            click("MHz");
            click("Cancel");
            return null;
        });
        // It is put back when the window says that it has closed.
        onScreen(() -> null);
        assertEquals(size, config.getTextSize());
        assertEquals(FrequencyUnit.KHZ, config.getFrequencyUnit());
    }

    @Test
    void itFitsOnASmallScreenWithEveryModem() throws Exception {
        for (ModemType type : MODEMS.types()) {
            config.setModem(type.id());
            make(Page.MODEM);
            assertTrue(window.getHeight() <= HIGHEST, type.name() + ": " + window.getHeight() + " high");
            assertTrue(window.getWidth() <= HIGHEST, type.name() + ": " + window.getWidth() + " wide");
            onScreen(() -> {
                window.dispose();
                return null;
            });
        }
    }
}

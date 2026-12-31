package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.serial.ComPorts.ComPort;
import org.junit.jupiter.api.Test;

import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** The list the COM port is picked from. */
class PortListTest {

    private static final ComPort INTEL = new ComPort("COM3", "Intel(R) Active Management Technology - SOL");
    private static final ComPort USB = new ComPort("COM6", "USB Serial Port");
    private static final ComPort OTHER = new ComPort("COM7", "Prolific USB-to-Serial Comm Port");

    private final List<ComPort> pc = new ArrayList<>();

    private PortList list(String saved, ComPort... ports) {
        pc.addAll(List.of(ports));
        return new PortList(saved, () -> List.copyOf(pc));
    }

    private static List<String> items(PortList list) {
        return IntStream.range(0, list.getItemCount()).mapToObj(list::getItemAt).toList();
    }

    private static String inTheBox(PortList list) {
        return ((JLabel) list.getRenderer().getListCellRendererComponent(new JList<>(), (String) list.getSelectedItem(), -1, false, false)).getText();
    }

    private static <T> T onScreen(Callable<T> what) throws Exception {
        FutureTask<T> task = new FutureTask<>(what);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    @Test
    void nothingCanBeTyped() {
        assertFalse(list("COM6", USB).isEditable());
    }

    @Test
    void theSavedPortIsPicked() {
        PortList list = list("COM7", USB, OTHER);
        assertEquals("COM7", list.port());
        assertEquals("COM7 — Prolific USB-to-Serial Comm Port", inTheBox(list));
    }

    /** Also when there is only one to pick instead: the user had another. The "6" was typed in 0.0.123. */
    @Test
    void aSavedPortThatIsNotThereIsCleared() {
        for (String saved : List.of("COM5", "6")) {
            pc.clear();
            PortList list = list(saved, USB);
            assertEquals("", list.port());
            assertEquals("Select a port", inTheBox(list));
        }
    }

    @Test
    void theOnlyPortIsPickedWhenNoneIsSaved() {
        assertEquals("COM6", list("", INTEL, USB).port());
        assertEquals("", list("", OTHER).port(), "there are two now");
    }

    @Test
    void aPortThatCanNotBeAModemIsNeverPickedByItself() {
        PortList list = list("", INTEL);
        assertEquals("", list.port());
        assertEquals(List.of(PortList.SHOW_ALL), items(list));
    }

    @Test
    void withoutPortsItSaysSo() {
        assertEquals("No ports found", inTheBox(list("")));
    }

    @Test
    void theRestIsThereOnceAskedFor() throws Exception {
        PortList list = list("COM6", INTEL, USB);
        assertEquals(List.of("COM6", PortList.SHOW_ALL), items(list));
        onScreen(() -> {
            list.setSelectedItem(PortList.SHOW_ALL);
            return null;
        });
        assertEquals(List.of("COM3", "COM6"), items(list));
        assertEquals("COM6", list.port());
        list.setSelectedItem("COM3");
        assertEquals("COM3", list.port());
    }

    /** It was picked from all ports before. */
    @Test
    void aSavedPortThatIsLeftOutIsStillPicked() {
        PortList list = list("COM3", INTEL, USB);
        assertEquals("COM3", list.port());
        assertEquals(List.of("COM3", "COM6"), items(list));
    }

    @Test
    void theSavedPortStaysWhenThePortsCanNotBeListed() {
        PortList list = new PortList("COM6", () -> {
            throw new UnsatisfiedLinkError("no native part");
        });
        assertEquals("COM6", list.port());
    }

    @Test
    void openingItLooksForPortsAgain() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        PortList list = onScreen(() -> list("COM6", USB));
        JFrame window = onScreen(() -> {
            JFrame made = new JFrame();
            made.add(list);
            made.pack();
            made.setVisible(true);
            return made;
        });
        try {
            pc.add(OTHER);
            onScreen(() -> {
                list.showPopup();
                return null;
            });
            assertEquals(List.of("COM6", "COM7"), items(list));
            assertEquals("COM6", list.port());
            pc.remove(USB);
            onScreen(() -> {
                list.hidePopup();
                list.showPopup();
                return null;
            });
            assertEquals(List.of("COM7"), items(list));
            assertEquals("", list.port());
        } finally {
            onScreen(() -> {
                window.dispose();
                return null;
            });
        }
    }
}

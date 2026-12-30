package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.serial.SerialByteListener;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The log a tester sends back. */
class ModemLogTest {

    @TempDir
    Path folder;

    /** Without the times. */
    private static List<String> lines(ModemLog log) throws IOException {
        return Files.readString(log.file()).lines().map(line -> line.replaceFirst("^\\d{4}-\\d\\d-\\d\\dT[\\d:.]+ ", ""))
                .toList();
    }

    private static void bytes(SerialByteListener to, boolean transmit, int... data) {
        byte[] bytes = new byte[data.length + 2];
        for (int i = 0; i < data.length; i++) {
            bytes[i + 1] = (byte) data[i];
        }
        to.onSerialBytes(transmit, bytes, 1, data.length);
    }

    @Test
    void whatIsRepeatedAllTheTimeIsOnlyCounted() throws Exception {
        List<String> alsoTold = new ArrayList<>();
        ModemLog log = ModemLog.start(folder, List.of("about this"));
        SerialByteListener port = log.traffic((transmit, data, offset, length) -> alsoTold.add(transmit + " " + length));
        for (int i = 0; i < 100; i++) {
            // Two questions in turn, each with the counter bit of the protocol the other way every time.
            int flag = i % 2 * 0x80;
            bytes(port, true, 0xAA, 0xFF, flag);
            bytes(port, false, 0xAA);
            bytes(port, false, 0xFF, 0x00);
            bytes(port, true, 0xAA, 0xFE, flag);
            bytes(port, false, 0xAA, 0xFE, 0x07);
        }
        log.note("something\r\nhappened");
        bytes(port, true, 0x01);
        log.close();
        log.close();
        log.note("too late");
        List<String> lines = lines(log);
        assertEquals("# about this", lines.getFirst());
        assertEquals("TX AA FF 00", lines.get(1));
        assertEquals("RX AA FF 00", lines.get(2));
        assertEquals("TX AA FE 00", lines.get(3));
        assertEquals("RX AA FE 07", lines.get(4));
        // Each of the four exchanges three times.
        assertEquals(12, lines.stream().filter(line -> line.startsWith("TX AA")).count());
        assertEquals(List.of("..   188 more like those before, up to here", "--   something\\r\\nhappened", "TX 01",
                "--   end of the log"), lines.subList(lines.size() - 4, lines.size()));
        assertEquals(500 + 1, alsoTold.size());
        assertEquals("true 3", alsoTold.getFirst());
    }

    /** Or the windows of an untested modem could do nothing. */
    @Test
    void aModemsOwnWindowsGetTheDriverItself() throws Exception {
        ModemDriver driver = FakeModem.bare("fake")
                .driver(new DriverContext(new DebugLog(folder), folder, () -> null, null, note -> {
                }));
        ModemLog log = ModemLog.start(folder, List.of());
        ModemDriver watched = log.watch(driver);
        assertNotSame(driver, watched);
        assertSame(driver, ModemLog.itself(watched));
        assertSame(driver, ModemLog.itself(driver));
        assertNull(ModemLog.itself(null));
        log.close();
    }

    /** A crash must not take the last lines with it. */
    @Test
    void whatHasComeIsInTheFileAfterAMoment() throws Exception {
        ModemLog log = ModemLog.start(folder, List.of());
        SerialByteListener port = log.traffic(null);
        bytes(port, true, 0x0D);
        bytes(port, false, 0x63, 0x6D);
        bytes(port, false, 0x64);
        for (int i = 0; lines(log).size() < 2; i++) {
            assertTrue(i < 200, "it took too long");
            Thread.sleep(20);
        }
        assertEquals(List.of("TX 0D", "RX 63 6D 64"), lines(log));
        log.close();
    }

    @Test
    void everythingTheDriverIsAskedAndReports() throws Exception {
        FakeModem fake = FakeModem.able("fake");
        fake.answers.countDown();
        ModemLog log = ModemLog.start(folder, List.of());
        int[] closed = {0};
        log.whenClosed(() -> closed[0]++);
        ModemDriver driver = log.watch(fake.driver(null));
        RecordingListener heard = new RecordingListener();
        assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), new RecordingPrompts(true), heard).connected());
        driver.call("N0BBB", true);
        fake.listener.linkUp("N0BBB", true);
        fake.listener.textReceived("hello\r");
        assertThrows(AssertionError.class, () -> driver.sendFec("x", new Fec(2, 100, Fec.Cycle.SHORT, 1)));
        assertTrue(driver.equals(driver));
        assertTrue(driver.isOpen());
        assertEquals(0, closed[0]);
        driver.close(false);
        assertEquals(1, closed[0]);
        // It got through to the program as well.
        assertEquals(List.of("up N0BBB via LONGPATH"), heard.only("up"));
        List<String> lines = lines(log);
        assertEquals("ASK  open(OwnCalls[callsign=, pactor=N0AAA], OptionValues, …, …)", lines.getFirst());
        assertTrue(lines.get(1).startsWith("DONE open in "), lines.get(1));
        assertEquals(List.of("NEWS linkUp(N0BBB, true)", "NEWS textReceived(hello\\r)"),
                lines.stream().filter(line -> line.startsWith("NEWS")).toList());
        assertTrue(lines.contains("ASK  call(N0BBB, true)"), lines.toString());
        // What nobody expected says where it happened.
        assertTrue(lines.stream().anyMatch(line -> line.startsWith("FAIL sendFec: java.lang.AssertionError")
                && line.contains("FakeModem")), lines.toString());
        assertTrue(lines.stream().noneMatch(line -> line.contains("isOpen")), lines.toString());
        assertEquals("--   end of the log", lines.getLast());
    }

    @Test
    void theOldestGoAndNothingElseDoes() throws Exception {
        Files.writeString(folder.resolve("init.ini"), "");
        Files.writeString(folder.resolve("log-mine.txt"), "");
        for (int day = 10; day < 25; day++) {
            Files.writeString(folder.resolve("log-202612" + day + "-120000.txt"), "");
        }
        ModemLog log = ModemLog.start(folder, List.of());
        log.close();
        try (Stream<Path> files = Files.list(folder)) {
            List<String> left = files.map(file -> file.getFileName().toString()).sorted().toList();
            assertEquals(12, left.size());
            assertTrue(left.containsAll(List.of("init.ini", "log-mine.txt", "log-20261224-120000.txt", "log-20261216-120000.txt")));
            assertFalse(left.contains("log-20261215-120000.txt"));
        }
    }
}

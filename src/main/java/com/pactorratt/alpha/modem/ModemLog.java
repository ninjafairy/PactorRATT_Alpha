package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.serial.SerialByteListener;

import java.io.BufferedWriter;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Everything that happens on one connection to a modem whose driver nobody has tried on a real one yet, for the user
 * to send back: what the program asked the driver for, every byte both ways, and what the driver made of it.
 *
 * <pre>
 * 2026-12-24T15:31:20.640 ASK  call(N0CALL, false)       what the program asked for
 * 2026-12-24T15:31:20.654 TX 1E                          bytes to the modem
 * 2026-12-24T15:31:20.960 RX 1E 87                       bytes from it
 * 2026-12-24T15:31:20.970 --   Pactor is on channel 31   what the driver and the program noted
 * 2026-12-24T15:31:21.100 DONE call in 460 ms            the end of what was asked
 * 2026-12-24T15:31:24.002 NEWS linkUp(N0CALL, false)     what the driver told the program
 * </pre>
 *
 * The byte lines are as the test rig records them, so what comes back can be decoded and replayed the same way. A
 * modem that is asked for news ten times a second would fill the file with the same few lines, so an exchange that
 * was just there three times is only counted.
 */
public final class ModemLog implements AutoCloseable {

    private static final int KEPT = 10;
    private static final Pattern OURS = Pattern.compile("log-\\d{8}-\\d{6}\\.txt");
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    private static final HexFormat HEX = HexFormat.ofDelimiter(" ").withUpperCase();

    /** Then only the bytes are left out. */
    private static final long LARGEST = 30_000_000;
    /** What came in pieces this close together is one line. */
    private static final long PAUSE_MS = 300;

    /** Longer ones are never the ones that are repeated all the time. */
    private static final int SHORT_EXCHANGE = 24;
    private static final int TIMES_WRITTEN = 3;
    private static final int REMEMBERED = 24;

    /** Asked all the time, or without a meaning of their own. */
    private static final Set<String> NOT_WORTH_IT = Set.of("isOpen", "fec", "missing", "transmitInhibited", "toString",
            "hashCode", "equals", "linkState");

    private final Path file;
    private BufferedWriter out;
    private long written;
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "modem-log");
        thread.setDaemon(true);
        return thread;
    });

    // What was sent last, and what came back since.
    private byte[] sent;
    private String sentAt;
    private long lastSent;
    private final StringBuilder received = new StringBuilder();
    private String receivedAt;
    private long lastReceived;
    /** How often each exchange was there, the latest last. */
    private final Map<String, Integer> exchanges = new LinkedHashMap<>(REMEMBERED, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
            return size() > REMEMBERED;
        }
    };
    private int leftOut;
    private String leftOutUntil;
    private Object lastState;
    private volatile Runnable ended = () -> {
    };

    private ModemLog(Path file) throws IOException {
        this.file = file;
        out = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
        clock.scheduleWithFixedDelay(this::quiet, PAUSE_MS, PAUSE_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * Starts a new one and deletes the oldest.
     *
     * @param folder the modem's own
     * @param about  the first lines: the program, the computer and the modem's options
     */
    public static ModemLog start(Path folder, List<String> about) throws IOException {
        Files.createDirectories(folder);
        List<Path> old;
        try (Stream<Path> files = Files.list(folder)) {
            old = files.filter(f -> OURS.matcher(f.getFileName().toString()).matches()).sorted().toList();
        }
        for (Path one : old.subList(0, Math.max(0, old.size() - KEPT + 1))) {
            Files.deleteIfExists(one);
        }
        ModemLog log = new ModemLog(folder.resolve("log-" + LocalDateTime.now().format(FILE_TIME) + ".txt"));
        about.forEach(line -> log.line("# " + line));
        return log;
    }

    public Path file() {
        return file;
    }

    // ---- what goes in

    /** For the bytes. @param more also gets them */
    public SerialByteListener traffic(SerialByteListener more) {
        return (transmit, data, offset, length) -> {
            byte[] bytes = Arrays.copyOfRange(data, offset, offset + length);
            if (transmit) {
                sent(bytes);
            } else {
                received(bytes);
            }
            if (more != null) {
                more.onSerialBytes(transmit, data, offset, length);
            }
        };
    }

    private synchronized void sent(byte[] bytes) {
        endExchange();
        sent = bytes;
        sentAt = now();
        lastSent = System.nanoTime();
    }

    private synchronized void received(byte[] bytes) {
        if (received.isEmpty()) {
            receivedAt = now();
        }
        received.append(received.isEmpty() ? "" : " ").append(HEX.formatHex(bytes));
        lastReceived = System.nanoTime();
    }

    /** Whatever the driver or the program notes, in words. */
    public synchronized void note(String text) {
        event("--  ", text);
    }

    private synchronized void event(String kind, String text) {
        endExchange();
        writeLeftOut();
        line(now() + " " + kind + " " + text.replace("\r", "\\r").replace("\n", "\\n"));
    }

    // ---- the driver, watched from outside

    /** The same driver, with everything it is asked and everything it reports in the log. */
    public ModemDriver watch(ModemDriver driver) {
        return (ModemDriver) Proxy.newProxyInstance(ModemLog.class.getClassLoader(), new Class<?>[] {ModemDriver.class},
                new WatchedDriver(driver));
    }

    /** The driver itself, watched or not. A modem's own windows need it, because they do more than any driver can. */
    public static ModemDriver itself(ModemDriver driver) {
        return driver != null && Proxy.isProxyClass(driver.getClass())
                && Proxy.getInvocationHandler(driver) instanceof WatchedDriver watched ? watched.driver : driver;
    }

    private final class WatchedDriver implements InvocationHandler {

        private final ModemDriver driver;

        private WatchedDriver(ModemDriver driver) {
            this.driver = driver;
        }

        @Override
        public Object invoke(Object self, Method method, Object[] args) throws Throwable {
            return switch (method.getName()) {
                case "equals" -> self == args[0];
                case "open" -> {
                    Object result = ask(driver, method, new Object[] {args[0], args[1],
                            watched(ModemPrompts.class, (ModemPrompts) args[2], "USER"),
                            watched(ModemListener.class, (ModemListener) args[3], "NEWS")});
                    if (!driver.isOpen()) {
                        close();
                    }
                    yield result;
                }
                case "close" -> {
                    Object result = ask(driver, method, args);
                    close();
                    yield result;
                }
                default -> ask(driver, method, args);
            };
        }
    }

    /** The same for a visit to the modem's settings. */
    public SettingsVisit watch(SettingsVisit visit) {
        return (SettingsVisit) Proxy.newProxyInstance(ModemLog.class.getClassLoader(), new Class<?>[] {SettingsVisit.class},
                (self, method, args) -> {
                    Object result = ask(visit, method, args);
                    if (method.getName().equals("close")) {
                        close();
                    }
                    return result;
                });
    }

    private Object ask(Object target, Method method, Object[] args) throws Throwable {
        String name = method.getName();
        boolean quiet = NOT_WORTH_IT.contains(name);
        long started = System.nanoTime();
        if (!quiet) {
            event("ASK ", name + told(args));
        }
        try {
            Object result = method.invoke(target, args);
            if (!quiet) {
                event("DONE", name + " in " + (System.nanoTime() - started) / 1_000_000 + " ms"
                        + (result == null ? "" : ": " + result));
            } else if (name.equals("linkState")) {
                state(result);
            }
            return result;
        } catch (InvocationTargetException e) {
            event("FAIL", name + ": " + trace(e.getCause()));
            throw e.getCause();
        }
    }

    private synchronized void state(Object state) {
        if (state != null && !state.equals(lastState)) {
            lastState = state;
            event("DONE", "linkState: " + state);
        }
    }

    private <T> T watched(Class<T> type, T target, String kind) {
        return type.cast(Proxy.newProxyInstance(ModemLog.class.getClassLoader(), new Class<?>[] {type},
                (self, method, args) -> {
                    event(kind, method.getName() + told(args));
                    try {
                        Object result = method.invoke(target, args);
                        if (result != null) {
                            event(kind, method.getName() + " answered " + result);
                        }
                        return result;
                    } catch (InvocationTargetException e) {
                        event("FAIL", method.getName() + ": " + trace(e.getCause()));
                        throw e.getCause();
                    }
                }));
    }

    private static String told(Object[] args) {
        return args == null ? "()" : Arrays.stream(args)
                .map(arg -> arg == null || arg instanceof String || arg instanceof Number || arg instanceof Boolean
                        || arg instanceof Record || arg instanceof Enum<?> || arg instanceof List<?> ? String.valueOf(arg)
                        : arg.getClass().getSimpleName().isEmpty() || Proxy.isProxyClass(arg.getClass()) ? "…"
                        : arg.getClass().getSimpleName())
                .collect(Collectors.joining(", ", "(", ")"));
    }

    /** Where it happened, for what nobody expected. The rest have a message that says enough. */
    private static String trace(Throwable e) {
        List<String> lines = new ArrayList<>(List.of(e.toString()));
        if (!(e instanceof IOException) && !(e instanceof InterruptedException)) {
            Arrays.stream(e.getStackTrace()).limit(12).forEach(at -> lines.add("    at " + at));
        }
        return String.join("\n", lines);
    }

    // ---- writing

    private static String now() {
        return LocalDateTime.now().format(TIME);
    }

    /** Nothing has come for a moment, so what did come is complete. The file is up to date if the program ends now. */
    private synchronized void quiet() {
        if ((System.nanoTime() - Math.max(lastSent, received.isEmpty() ? lastSent : lastReceived)) / 1_000_000 >= PAUSE_MS) {
            endExchange();
        }
        try {
            if (out != null) {
                out.flush();
            }
        } catch (IOException e) {
            stop();
        }
    }

    private void endExchange() {
        if (sent == null && received.isEmpty()) {
            return;
        }
        String tx = sent == null ? "" : HEX.formatHex(sent);
        String rx = received.toString();
        int times = tx.length() + rx.length() > SHORT_EXCHANGE * 3 * 2 ? 0 : exchanges.merge(tx + "|" + rx, 1, Integer::sum);
        if (times > TIMES_WRITTEN) {
            leftOut++;
            leftOutUntil = now();
        } else if (written < LARGEST) {
            writeLeftOut();
            if (sent != null) {
                line(sentAt + " TX " + tx);
            }
            if (!rx.isEmpty()) {
                line(receivedAt + " RX " + rx);
            }
        }
        sent = null;
        received.setLength(0);
    }

    private void writeLeftOut() {
        if (leftOut > 0) {
            line(leftOutUntil + " ..   " + leftOut + " more like those before, up to here");
            leftOut = 0;
        }
    }

    private synchronized void line(String text) {
        if (out == null) {
            return;
        }
        try {
            out.write(text);
            out.write("\r\n");
            written += text.length() + 2;
        } catch (IOException e) {
            stop();
        }
    }

    /** A full disk must not stop the modem. */
    private void stop() {
        BufferedWriter closing = out;
        out = null;
        clock.shutdown();
        if (closing != null) {
            try {
                closing.close();
            } catch (IOException e) {
                // What is written stays.
            }
        }
    }

    /** Nothing more goes in. May be called again. */
    @Override
    public void close() {
        synchronized (this) {
            if (out == null) {
                return;
            }
            endExchange();
            writeLeftOut();
            line(now() + " --   end of the log");
            stop();
        }
        // Not while this is locked: it may be waiting for something that is writing here.
        ended.run();
    }

    /** Run once it is closed. */
    public void whenClosed(Runnable then) {
        ended = then;
    }
}

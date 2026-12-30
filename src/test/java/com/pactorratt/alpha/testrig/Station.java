package com.pactorratt.alpha.testrig;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/** The runner's handle on one running copy of the program. */
final class Station {

    /** Something didn't happen as the scenario expected. */
    static final class Failed extends RuntimeException {
        Failed(String message) {
            super(message);
        }
    }

    /** One look at what a station shows. */
    record State(JsonObject json) {
        boolean flag(String name) {
            return json.has(name) && json.get(name).getAsBoolean();
        }

        boolean connected() {
            return flag("connected") && !flag("busy");
        }

        boolean linked() {
            return flag("linked");
        }

        List<JsonObject> windows(String kind) {
            List<JsonObject> out = new ArrayList<>();
            for (JsonElement w : json.getAsJsonArray("windows")) {
                if (w.getAsJsonObject().get("kind").getAsString().equals(kind)) {
                    out.add(w.getAsJsonObject());
                }
            }
            return out;
        }

        /** The newest window of a kind, live ones first, or null. */
        JsonObject window(String kind) {
            JsonObject found = null;
            for (JsonObject w : windows(kind)) {
                if (found == null || !flagOf(found, "live") || flagOf(w, "live")) {
                    found = w;
                }
            }
            return found;
        }

        private static boolean flagOf(JsonObject w, String name) {
            return w.has(name) && w.get(name).getAsBoolean();
        }

        boolean iss() {
            return role().equals("ISS");
        }

        boolean irs() {
            return role().equals("IRS");
        }

        /** Empty while the program doesn't know. */
        private String role() {
            JsonObject arq = window("arq");
            return linked() && arq != null ? arq.get("role").getAsString() : "";
        }

        String field(String kind, String name) {
            JsonObject w = window(kind);
            JsonObject fields = w == null ? null : w.getAsJsonObject("fields");
            return fields == null || !fields.has(name) ? "" : fields.get(name).getAsString();
        }

        /** {@code on}, {@code off}, with {@code ,selected} and {@code ,hidden}; empty when not there. */
        String button(String kind, String label) {
            JsonObject w = window(kind);
            JsonObject buttons = w == null ? null : w.getAsJsonObject("buttons");
            return buttons == null || !buttons.has(label) ? "" : buttons.get(label).getAsString();
        }

        String dialogs() {
            StringBuilder out = new StringBuilder();
            for (JsonObject d : windows("dialog")) {
                out.append('[').append(d.get("title").getAsString()).append("] ").append(d.get("labels")).append(' ');
            }
            return out.toString().trim();
        }
    }

    final String name;
    final String call;
    final Path folder;
    private final List<String> command;
    private final int controlPort;

    private Process process;
    private Socket socket;
    private BufferedReader in;
    private PrintWriter out;

    /** @param command the start command without its control-port option, which goes in second */
    Station(String name, String call, Path folder, List<String> command) throws IOException {
        this.name = name;
        this.call = call;
        this.folder = folder;
        this.command = command;
        try (ServerSocket free = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            controlPort = free.getLocalPort();
        }
    }

    boolean running() {
        return process != null && process.isAlive();
    }

    /** Starts the program and clicks through its startup warning. */
    void start() throws IOException {
        List<String> full = new ArrayList<>(command);
        full.add(1, "-D" + StationMain.CONTROL_PORT + "=" + controlPort);
        process = new ProcessBuilder(full).directory(folder.toFile())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(folder.resolve("console.log").toFile()))
                .start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (socket == null) {
            try {
                socket = new Socket(InetAddress.getLoopbackAddress(), controlPort);
            } catch (IOException e) {
                if (!process.isAlive() || System.nanoTime() > deadline) {
                    throw new Failed(name + " did not start. See " + folder.resolve("console.log"));
                }
                sleep(100);
            }
        }
        in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8);
        waitFor("startup warning", 30, s -> s.dialogs().contains("Warning"));
        press("dialog:Warning", "Risk it for the Biscuit");
        waitFor("main window", 30, s -> s.flag("started") && s.window("main") != null);
    }

    /** Exits from the File menu. Answers an exit question with Abort, and stops the program if it hangs. */
    boolean exit() {
        if (!running()) {
            disconnectControl();
            return true;
        }
        try {
            for (int i = 0; i < 5 && !state().dialogs().isEmpty(); i++) {
                close("dialog");
            }
            chooseExit();
            if (!process.waitFor(2, TimeUnit.SECONDS) && state().dialogs().contains("Exit PactorRATT_Alpha")) {
                press("dialog:Exit PactorRATT_Alpha", "Abort");
            }
        } catch (RuntimeException | InterruptedException e) {
            // It may already have gone. Otherwise it is stopped below.
        }
        return awaitExit(20);
    }

    /** File > Exit. The program may be gone before it can answer, which is fine. */
    void chooseExit() {
        try {
            menu("File", "Exit");
        } catch (Failed e) {
            try {
                if (!process.waitFor(5, TimeUnit.SECONDS)) {
                    throw e;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw e;
            }
        }
    }

    /** @return false when the program had to be stopped by force */
    boolean awaitExit(int seconds) {
        boolean clean = false;
        try {
            clean = process.waitFor(seconds, TimeUnit.SECONDS);
            if (!clean) {
                process.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        disconnectControl();
        return clean;
    }

    private void disconnectControl() {
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (IOException ignored) {
            // Already gone.
        }
        socket = null;
    }

    /** Last resort, so a runner that fails can't leave a station running. */
    void stopByForce() {
        if (running()) {
            process.destroyForcibly();
        }
    }

    // ---- doing things

    void press(String window, String button) {
        JsonObject request = request("press");
        request.addProperty("window", window);
        request.addProperty("button", button);
        send(request);
    }

    void menu(String... path) {
        JsonObject request = request("menu");
        JsonArray names = new JsonArray();
        for (String p : path) {
            names.add(p);
        }
        request.add("path", names);
        send(request);
    }

    void type(String window, String field, String text) {
        JsonObject request = request("type");
        request.addProperty("window", window);
        request.addProperty("field", field);
        request.addProperty("text", text);
        send(request);
    }

    /** Types it and presses Enter. */
    void enter(String window, String field, String text) {
        JsonObject request = request("enter");
        request.addProperty("window", window);
        request.addProperty("field", field);
        request.addProperty("text", text);
        send(request);
    }

    /** The dial frequency in kHz, as if it had been typed. */
    void tune(String khz) {
        JsonObject request = request("tune");
        request.addProperty("khz", khz);
        send(request);
    }

    /** One of the modem's own settings, as the editor sets it. @param value null for the modem's own */
    void parameter(String key, String value) {
        if (!choose(key, value)) {
            throw new Failed(name + ": " + key + " " + value + " only counts from the next connect");
        }
    }

    /** The same. @return false when it only counts from the next connect */
    boolean choose(String key, String value) {
        JsonObject request = request("parameter");
        request.addProperty("key", key);
        if (value != null) {
            request.addProperty("value", value);
        }
        String told = send(request).get("told").getAsString();
        if (told.contains("next connect:")) {
            throw new Failed(name + ": " + key + " " + value + ": " + told);
        }
        return told.startsWith("The modem has it now");
    }

    void close(String window) {
        JsonObject request = request("close");
        request.addProperty("window", window);
        send(request);
    }

    // ---- looking

    State state() {
        return new State(send(request("state")));
    }

    State waitFor(String what, int seconds, Predicate<State> until) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        State last = state();
        while (!until.test(last)) {
            if (System.nanoTime() > deadline) {
                String dialogs = last.dialogs();
                throw new Failed(name + ": no " + what + " within " + seconds + " s"
                        + (dialogs.isEmpty() ? "" : ", dialog open: " + dialogs)
                        + ", notice: " + last.field("arq", "notice") + " " + last.field("fec", "notice"));
            }
            sleep(100);
            last = state();
        }
        return last;
    }

    void expect(String what, Predicate<State> test) {
        if (!test.test(state())) {
            throw new Failed(name + ": expected " + what);
        }
    }

    /** Waits until the program has sent nothing but polls for a while, so late commands are captured here. */
    void settle(int quietMillis) {
        sleep(300);
        waitFor("quiet", 60, s -> s.json().get("quietMillis").getAsLong() >= quietMillis);
    }

    /** Waits until the program has sent this command, looking from {@code from} in the capture on. */
    void waitForCommand(String command, long from, int seconds) throws IOException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (!CaptureScript.of(captureSince(from), call, "-").contains("cmd " + command)) {
            if (System.nanoTime() > deadline) {
                throw new Failed(name + ": " + command + " not sent within " + seconds + " s");
            }
            sleep(200);
        }
    }

    long captureSize() throws IOException {
        Path file = folder.resolve(StationMain.CAPTURE);
        return Files.exists(file) ? Files.size(file) : 0;
    }

    String captureSince(long from) throws IOException {
        Path file = folder.resolve(StationMain.CAPTURE);
        if (!Files.exists(file)) {
            return "";
        }
        byte[] all = Files.readAllBytes(file);
        return new String(all, (int) from, all.length - (int) from, StandardCharsets.UTF_8);
    }

    private static JsonObject request(String what) {
        JsonObject request = new JsonObject();
        request.addProperty("do", what);
        return request;
    }

    private JsonObject send(JsonObject request) {
        try {
            if (socket == null) {
                throw new Failed(name + " is not running");
            }
            out.println(request);
            String line = in.readLine();
            if (line == null) {
                throw new Failed(name + " closed while asked to " + request);
            }
            JsonObject reply = JsonParser.parseString(line).getAsJsonObject();
            if (!reply.get("ok").getAsBoolean()) {
                throw new Failed(name + ": " + reply.get("error").getAsString());
            }
            return reply;
        } catch (IOException e) {
            throw new Failed(name + " stopped answering: " + e.getMessage());
        }
    }

    static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Failed("Interrupted");
        }
    }
}

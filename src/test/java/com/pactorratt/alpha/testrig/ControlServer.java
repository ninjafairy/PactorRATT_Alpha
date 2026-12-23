package com.pactorratt.alpha.testrig;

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

/** Takes the runner's requests, one JSON object per line, from this PC only. */
final class ControlServer {

    private final ServerSocket server;
    private final WindowDriver windows;

    ControlServer(int port, WindowDriver windows) throws IOException {
        this.server = new ServerSocket(port, 1, InetAddress.getLoopbackAddress());
        this.windows = windows;
    }

    void start() {
        Thread t = new Thread(this::serve, "rig-control");
        t.setDaemon(true);
        t.start();
    }

    private void serve() {
        while (true) {
            try (Socket socket = server.accept();
                 BufferedReader in = new BufferedReader(
                         new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                 PrintWriter out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8)) {
                String line;
                while ((line = in.readLine()) != null) {
                    out.println(answer(line));
                }
            } catch (IOException ignored) {
                // The runner went away. Wait for another.
            }
        }
    }

    private String answer(String line) {
        JsonObject reply;
        try {
            JsonObject request = JsonParser.parseString(line).getAsJsonObject();
            reply = windows.run(request);
            reply.addProperty("ok", true);
        } catch (Exception e) {
            reply = new JsonObject();
            reply.addProperty("ok", false);
            reply.addProperty("error", e.getMessage() == null ? e.toString() : e.getMessage());
        }
        return reply.toString();
    }
}

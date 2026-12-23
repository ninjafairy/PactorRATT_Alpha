package com.pactorratt.alpha.testrig;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Carries messages between simulated TNCs, in place of the audio cable. */
interface SimAir {

    void send(String message);

    /** Messages from the other TNCs arrive one at a time, never on the sender's thread. */
    void listen(Consumer<String> receiver);

    /** Two ends in one process. */
    static SimAir[] pair() {
        final class End implements SimAir {
            private final ExecutorService delivery = Executors.newSingleThreadExecutor(SimAir::daemon);
            private volatile Consumer<String> receiver = m -> { };
            private End other;

            @Override
            public void send(String message) {
                other.delivery.execute(() -> other.receiver.accept(message));
            }

            @Override
            public void listen(Consumer<String> receiver) {
                this.receiver = receiver;
            }
        }
        End a = new End();
        End b = new End();
        a.other = b;
        b.other = a;
        return new SimAir[] {a, b};
    }

    /** One end in this process, joined to a {@link Hub} in another. */
    static SimAir connect(int hubPort) throws IOException {
        Socket socket = new Socket(InetAddress.getLoopbackAddress(), hubPort);
        socket.setTcpNoDelay(true);
        PrintWriter out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8);
        return new SimAir() {
            @Override
            public synchronized void send(String message) {
                out.println(message);
            }

            @Override
            public void listen(Consumer<String> receiver) {
                daemon(() -> forEachLine(socket, receiver)).start();
            }
        };
    }

    /** Passes each line from one client on to every other. This PC only. */
    final class Hub implements AutoCloseable {
        private final ServerSocket server;
        private final List<PrintWriter> clients = new CopyOnWriteArrayList<>();

        Hub() throws IOException {
            server = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
            daemon(this::accept).start();
        }

        int port() {
            return server.getLocalPort();
        }

        private void accept() {
            while (!server.isClosed()) {
                try {
                    Socket socket = server.accept();
                    socket.setTcpNoDelay(true);
                    PrintWriter own = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8);
                    clients.add(own);
                    daemon(() -> {
                        forEachLine(socket, line -> {
                            for (PrintWriter client : clients) {
                                if (client != own) {
                                    synchronized (client) {
                                        client.println(line);
                                    }
                                }
                            }
                        });
                        clients.remove(own);
                    }).start();
                } catch (IOException e) {
                    return;
                }
            }
        }

        @Override
        public void close() throws IOException {
            server.close();
        }
    }

    private static void forEachLine(Socket socket, Consumer<String> action) {
        try (socket; BufferedReader in = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                action.accept(line);
            }
        } catch (IOException ignored) {
            // The other side closed.
        }
    }

    private static Thread daemon(Runnable r) {
        Thread t = new Thread(r, "sim-air");
        t.setDaemon(true);
        return t;
    }
}

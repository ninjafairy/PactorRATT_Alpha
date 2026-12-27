package com.pactorratt.alpha.onair;

import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Against a server on this computer. */
class ReportSenderTest {

    private final List<String> log = new CopyOnWriteArrayList<>();
    /** Method, path, content type, user agent and activity of each request. */
    private final List<String> got = new CopyOnWriteArrayList<>();
    private volatile int status = 204;
    /** The server answers once this is open. */
    private volatile CountDownLatch answers = new CountDownLatch(0);
    private HttpServer server;
    private URI address;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "test-server");
            t.setDaemon(true);
            return t;
        }));
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            got.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                    + exchange.getRequestHeaders().getFirst("Content-Type") + " "
                    + exchange.getRequestHeaders().getFirst("User-Agent") + " "
                    + JsonParser.parseString(body).getAsJsonObject().get("activity").getAsString());
            try {
                answers.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (status == 302) {
                exchange.getResponseHeaders().add("Location", "/elsewhere");
            }
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
        address = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/checkin/pactorratt");
    }

    @AfterEach
    void stop() {
        answers.countDown();
        server.stop(0);
    }

    private ReportSender sender() {
        return new ReportSender(address, "PactorRATT/test", log::add);
    }

    private static String request(String activity) {
        return "POST /checkin/pactorratt application/json PactorRATT/test " + activity;
    }

    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 400 && !done.getAsBoolean(); i++) {
            Thread.sleep(25);
        }
        assertTrue(done.getAsBoolean());
    }

    @Test
    void postsEachReportAndLogsHowItWent() throws Exception {
        ReportSender sender = sender();
        for (int answer : new int[] {204, 200, 404, 500, 302}) {
            status = answer;
            int before = log.size();
            sender.send(OnAirReportTest.report("Listening"));
            await(() -> log.size() > before);
        }
        String fine = "On-air report sent: Listening, 14089.5 kHz";
        assertEquals(List.of(fine, fine, "On-air report not sent: the server answered 404",
                "On-air report not sent: the server answered 500", "On-air report not sent: the server answered 302"), log);
        // Not one more: none was sent again, and the redirect wasn't followed.
        assertEquals(List.of(request("Listening"), request("Listening"), request("Listening"), request("Listening"),
                request("Listening")), got);
        sender.close(1_000);
    }

    @Test
    void onlyTheNewestWaitsForASlowServer() throws Exception {
        answers = new CountDownLatch(1);
        ReportSender sender = sender();
        sender.send(OnAirReportTest.report("Idle"));
        await(() -> got.size() == 1);
        sender.send(OnAirReportTest.report("Listening"));
        sender.send(OnAirReportTest.report("QRT"));
        answers.countDown();
        sender.close(5_000);
        assertEquals(List.of(request("Idle"), request("QRT")), got);
    }

    @Test
    void closingWaitsForTheLastOneButNotForLong() throws Exception {
        ReportSender sender = sender();
        sender.send(OnAirReportTest.report("QRT"));
        sender.close(5_000);
        assertEquals(List.of(request("QRT")), got);
        sender.send(OnAirReportTest.report("Listening"));
        assertEquals(1, got.size());

        answers = new CountDownLatch(1);
        ReportSender stuck = sender();
        stuck.send(OnAirReportTest.report("QRT"));
        long started = System.nanoTime();
        stuck.close(300);
        assertTrue((System.nanoTime() - started) / 1_000_000 < 3_000);
        assertTrue(log.contains("On-air report not sent: the server didn't answer before the program closed"), log.toString());
    }

    @Test
    void nobodyThereIsOneLineInTheLog() throws Exception {
        server.stop(0);
        ReportSender sender = sender();
        sender.send(OnAirReportTest.report("Listening"));
        await(() -> !log.isEmpty());
        sender.close(1_000);
        assertEquals(1, log.size());
        assertTrue(log.getFirst().startsWith("On-air report not sent: ConnectException"), log.toString());
    }

    @Test
    void withoutAReportThereIsNoThread() {
        ReportSender sender = sender();
        assertTrue(Thread.getAllStackTraces().keySet().stream().noneMatch(t -> t.getName().equals("on-air-report") && t.isAlive()
                && !t.isDaemon()));
        sender.close(1_000);
        assertEquals(List.of(), got);
        assertEquals(List.of(), log);
    }
}

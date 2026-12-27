package com.pactorratt.alpha.testrig;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * The server for both stations' on-air reports, on this PC. It checks each by {@code docs/On_Air_Report_Format.md} and
 * keeps it for the scenario to look at. It can pass them on to a real server too.
 */
final class ReportCatcher implements AutoCloseable {

    /** How it answers the stations. */
    enum Answer { NORMAL, REFUSE, NEVER }

    /**
     * @param wrong what is against the format, or empty
     * @param gapMs since this station's report before, or a large number for its first
     */
    record Got(String call, String activity, String status, String center, int level, String modem, long atMs, long gapMs, String wrong) {
        /** Sent only because 5 minutes were over. */
        boolean isPeriodic() {
            return gapMs > PERIOD_MS - 500 && gapMs < Integer.MAX_VALUE;
        }
    }

    static final long PERIOD_MS = 300_000;
    private static final List<String> FIELDS = List.of("callsign", "station", "cf_khz", "activity", "status", "locator", "mode",
            "level", "modem", "software", "last_seen_utc", "source", "simulated");

    private final HttpServer server;
    /** Null for none. */
    private final URI passOnTo;
    private final HttpClient client;
    private final StringBuilder log = new StringBuilder();
    private final List<Got> unread = new ArrayList<>();
    private final Map<String, Long> lastAt = new HashMap<>();
    private volatile Answer answer = Answer.NORMAL;

    /** @param passOnTo a server that is to get them as well, or null */
    ReportCatcher(URI passOnTo) throws IOException {
        this.passOnTo = passOnTo;
        client = passOnTo == null ? null : HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "report-catcher");
            t.setDaemon(true);
            return t;
        }));
        server.createContext("/", this::take);
        server.start();
    }

    String address() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/checkin/pactorratt";
    }

    void answer(Answer how) {
        answer = how;
    }

    synchronized String log() {
        return log.toString();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    // ---- what the scenarios ask

    /** Forgets what came so far. */
    synchronized void clear() {
        unread.clear();
    }

    /** The station's next report, which has to say this. One that was only due after 5 minutes is passed over. */
    Got expect(Station from, String activity, int withinSeconds) {
        return expect(from, activity, withinSeconds, false);
    }

    /** The one after 5 minutes. */
    Got expectPeriodic(Station from, String activity) {
        return expect(from, activity, (int) (PERIOD_MS / 1000) + 10, true);
    }

    private Got expect(Station from, String activity, int withinSeconds, boolean periodic) {
        long deadline = System.nanoTime() + withinSeconds * 1_000_000_000L;
        Got next;
        while ((next = take(from.call, periodic)) == null) {
            if (System.nanoTime() > deadline) {
                throw new Station.Failed(from.name + ": no report \"" + activity + "\" within " + withinSeconds + " s");
            }
            Station.sleep(50);
        }
        Rig.check(next.wrong.isEmpty(), from.name + ": a report is against the format: " + next.wrong);
        Rig.check(next.activity.equals(activity),
                from.name + ": reported \"" + next.activity + "\", expected \"" + activity + "\"");
        return next;
    }

    /** Its newest that wasn't asked for yet, or null. */
    synchronized Got latest(Station from) {
        return unread.stream().filter(got -> got.call.equals(from.call)).reduce((a, b) -> b).orElse(null);
    }

    /** No report from either station for so long, and none that wasn't asked for before. */
    void quiet(int seconds) {
        Station.sleep(seconds * 1000L);
        synchronized (this) {
            unread.removeIf(Got::isPeriodic);
            Rig.check(unread.isEmpty(), "reports that shouldn't be there: " + unread);
        }
    }

    private synchronized Got take(String call, boolean periodic) {
        for (Got got : unread) {
            if (got.call.equals(call) && got.isPeriodic() == periodic) {
                unread.remove(got);
                return got;
            }
        }
        return null;
    }

    // ---- the server

    private void take(HttpExchange exchange) throws IOException {
        long atMs = System.nanoTime() / 1_000_000;
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String wrong = wrong(exchange, body);
        Answer how = answer;
        int status = how == Answer.REFUSE ? 503 : 204;
        String passedOn = "";
        // Never one that isn't marked: it would look like a real station there.
        if (passOnTo != null && how == Answer.NORMAL && wrong.isEmpty()) {
            status = passOn(body);
            passedOn = ", passed on: " + (status == 502 ? "no answer" : status);
        }
        synchronized (this) {
            log.append(Instant.now()).append(' ').append(how == Answer.NORMAL ? "" : how + " ").append(body)
                    .append(passedOn).append(wrong.isEmpty() ? "" : "  WRONG: " + wrong).append(System.lineSeparator());
            unread.add(read(body, atMs, wrong));
        }
        if (how == Answer.NEVER) {
            // Until the station gives up. The thread ends with the program.
            Station.sleep(60_000);
        }
        exchange.sendResponseHeaders(status, -1);
        exchange.close();
    }

    private Got read(String body, long atMs, String wrong) {
        try {
            JsonObject report = JsonParser.parseString(body).getAsJsonObject();
            String call = report.get("callsign").getAsString();
            Long before = lastAt.put(call, atMs);
            return new Got(call, report.get("activity").getAsString(), report.get("status").getAsString(), report.get("cf_khz").getAsString(),
                    report.get("level").getAsInt(), report.get("modem").getAsString(), atMs, before == null ? Integer.MAX_VALUE : atMs - before, wrong);
        } catch (RuntimeException e) {
            return new Got("?", body, "", "", 0, "", atMs, Integer.MAX_VALUE, wrong.isEmpty() ? e.toString() : wrong);
        }
    }

    private int passOn(String body) {
        try {
            HttpRequest request = HttpRequest.newBuilder(passOnTo).timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json").header("User-Agent", "PactorRATT/testrig")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IOException e) {
            return 502;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 502;
        }
    }

    /** By the document, not by the program's code. @return what is wrong, or empty */
    static String wrong(HttpExchange exchange, String body) {
        List<String> wrong = new ArrayList<>();
        if (!exchange.getRequestMethod().equals("POST") || !exchange.getRequestURI().getPath().equals("/checkin/pactorratt")) {
            wrong.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
        }
        if (!"application/json".equals(exchange.getRequestHeaders().getFirst("Content-Type"))) {
            wrong.add("the content type");
        }
        String agent = exchange.getRequestHeaders().getFirst("User-Agent");
        if (agent == null || !agent.startsWith("PactorRATT/")) {
            wrong.add("the user agent");
        }
        wrong.addAll(wrong(body));
        return String.join(", ", wrong);
    }

    static List<String> wrong(String body) {
        List<String> wrong = new ArrayList<>();
        JsonObject report;
        try {
            report = JsonParser.parseString(body).getAsJsonObject();
        } catch (RuntimeException e) {
            return List.of("not a JSON object");
        }
        if (!List.copyOf(report.keySet()).equals(FIELDS)) {
            return List.of("the fields are " + report.keySet());
        }
        Map<String, String> texts = Map.of("callsign", "(?=.*[A-Z])(?=.*[0-9])[A-Z0-9/]{3,16}", "station", "[A-Za-z0-9]{8}",
                "activity", "Idle|Listening|CQ|FEC|QRT|QSO|(Calling|QSO with) \\S{3,}", "locator", "[A-R]{2}[0-9]{2}[a-x]{2}",
                "mode", "PACTOR", "modem", "PK-232|PK-900|DXP38|PTC-II(e|ex|pro|usb|Iusb)?|P4dragon", "software", "PactorRATT_Alpha \\S+",
                "last_seen_utc", "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z", "source", "ptr");
        texts.forEach((field, form) -> {
            if (!report.getAsJsonPrimitive(field).isString() || !report.get(field).getAsString().matches(form)) {
                wrong.add(field + " " + report.get(field));
            }
        });
        if (!report.getAsJsonPrimitive("status").isString()
                || !report.get("status").getAsString().matches("(?! )[A-Za-z0-9 .,?!'\\-:/()@#+=%*]{0,60}(?<! )")) {
            wrong.add("status " + report.get("status"));
        }
        if (report.get("activity").getAsString().length() > 40) {
            wrong.add("the activity is too long");
        }
        if (!body.matches(".*\"cf_khz\":\\d{4,6}(\\.\\d{1,3})?,.*")) {
            wrong.add("cf_khz " + report.get("cf_khz"));
        }
        if (!body.matches(".*\"level\":[1-4],.*")) {
            wrong.add("level " + report.get("level"));
        }
        // A test station has to say so, or it gets onto the public list.
        if (!body.contains("\"simulated\":true")) {
            wrong.add("it isn't marked as simulated");
        }
        return wrong;
    }
}

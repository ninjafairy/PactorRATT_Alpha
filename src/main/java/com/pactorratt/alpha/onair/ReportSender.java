package com.pactorratt.alpha.onair;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Sends on-air reports to the server, on a thread of its own. One that fails isn't sent again, because the next one
 * has everything in it. Until the first report, nothing of this exists: no thread and no connection.
 */
public final class ReportSender {

    private static final Duration CONNECT = Duration.ofSeconds(5);
    private static final long WHOLE_SECONDS = 10;

    private final URI server;
    private final String userAgent;
    private final Consumer<String> log;
    /** Only the newest one waits, when the server is slow. */
    private final AtomicReference<OnAirReport> waiting = new AtomicReference<>();
    /** Guarded by this. */
    private ExecutorService thread;
    /** Guarded by this. */
    private boolean closed;
    /** Only on {@link #thread}. */
    private HttpClient client;

    /** @param log for the debug log, called on any thread */
    public ReportSender(URI server, String userAgent, Consumer<String> log) {
        this.server = server;
        this.userAgent = userAgent;
        this.log = log;
    }

    /** Doesn't block. */
    public synchronized void send(OnAirReport report) {
        if (closed) {
            return;
        }
        if (thread == null) {
            thread = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "on-air-report");
                t.setDaemon(true);
                return t;
            });
        }
        waiting.set(report);
        thread.execute(this::sendWaiting);
    }

    /** Lets what is on its way go out, but not for longer than this. */
    public void close(long waitMs) {
        ExecutorService ending;
        synchronized (this) {
            closed = true;
            ending = thread;
        }
        if (ending == null) {
            return;
        }
        ending.shutdown();
        try {
            if (!ending.awaitTermination(waitMs, TimeUnit.MILLISECONDS)) {
                log.accept("On-air report not sent: the server didn't answer before the program closed");
                ending.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void sendWaiting() {
        OnAirReport report = waiting.getAndSet(null);
        if (report == null) {
            return;
        }
        String failure = post(report.toJson(Instant.now()));
        log.accept(failure == null
                ? "On-air report sent: " + report.activity() + ", " + report.centerKhz().toPlainString() + " kHz"
                : "On-air report not sent: " + failure);
    }

    /** @return why it failed, or null */
    private String post(String body) {
        CompletableFuture<HttpResponse<Void>> answer = null;
        try {
            if (client == null) {
                client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(CONNECT)
                        .followRedirects(HttpClient.Redirect.NEVER).build();
            }
            HttpRequest request = HttpRequest.newBuilder(server).header("Content-Type", "application/json")
                    .header("User-Agent", userAgent).POST(HttpRequest.BodyPublishers.ofString(body)).build();
            answer = client.sendAsync(request, HttpResponse.BodyHandlers.discarding());
            int status = answer.get(WHOLE_SECONDS, TimeUnit.SECONDS).statusCode();
            return status / 100 == 2 ? null : "the server answered " + status;
        } catch (TimeoutException e) {
            answer.cancel(true);
            return "no answer in " + WHOLE_SECONDS + " seconds";
        } catch (InterruptedException e) {
            answer.cancel(true);
            Thread.currentThread().interrupt();
            return "the program is closing";
        } catch (ExecutionException e) {
            return reason(e.getCause());
        } catch (RuntimeException e) {
            return reason(e);
        }
    }

    private static String reason(Throwable e) {
        return e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
    }
}

package mcassistant.probe;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import mcassistant.core.ApiOutcome;
import mcassistant.core.ChatApiClient;
import mcassistant.core.search.SearchApiClient;
import mcassistant.core.search.SearchStatus;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;

final class ResponseLimitTests {
    private static final String FIXTURE = "local-placeholder";
    private static final String BODY = "{\"choices\":[{\"message\":{\"content\":\"ok\"}}],"
            + "\"results\":[{\"title\":\"title\"}],\"padding\":\"%s\"}";

    static void run(Checks c) throws IOException {
        boolean full = Boolean.getBoolean("mcassistant.fullTimeouts");
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        byte[] exact = BODY.formatted("x".repeat(ChatApiClient.MAX_RESPONSE_BYTES - BODY.formatted("").length()))
                .getBytes(StandardCharsets.UTF_8);
        byte[] large = BODY.formatted("海".repeat(350000)).getBytes(StandardCharsets.UTF_8);
        server.createContext("/exact", e -> send(e, exact, false));
        server.createContext("/fixed", e -> send(e, large, false));
        server.createContext("/chunks", e -> send(e, large, true));
        server.createContext("/stall", e -> {
            try (e) {
                e.getRequestBody().readAllBytes();
                e.sendResponseHeaders(200, 0);
                var out = e.getResponseBody();
                out.write(' ');
                out.flush();
                try {
                    Thread.sleep(full ? 75000 : 1500);
                    out.write(BODY.formatted("").getBytes(StandardCharsets.UTF_8));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        try (var pool = Executors.newVirtualThreadPerTaskExecutor(); var http = HttpClient.newHttpClient()) {
            server.setExecutor(pool);
            server.start();
            try {
                var deadline = Duration.ofSeconds(5);
                var chat = new ChatApiClient(http, deadline, true);
                for (String path : new String[]{"/exact", "/fixed", "/chunks"}) {
                    boolean allowed = path.equals("/exact");
                    c.equal(allowed ? ApiOutcome.SUCCESS : ApiOutcome.RESPONSE_TOO_LARGE,
                            chat.ask(base + path, "model", FIXTURE, "test").outcome(), "Chat byte limit " + path);
                    var search = new SearchApiClient(http, deadline, base + path);
                    c.equal(allowed ? SearchStatus.SUCCESS : SearchStatus.RESPONSE_TOO_LARGE,
                            search.search(FIXTURE, "test").status(), "Search byte limit " + path);
                }
                var chatDeadline = full ? Duration.ofSeconds(60) : Duration.ofMillis(400);
                var searchDeadline = full ? Duration.ofSeconds(20) : Duration.ofMillis(400);
                long start = System.nanoTime();
                c.equal(ApiOutcome.TIMEOUT, new ChatApiClient(http, chatDeadline, true)
                        .ask(base + "/stall", "model", FIXTURE, "test").outcome(), "Timeout after chat headers");
                if (full) verifyElapsed(c, start, chatDeadline, "Chat");
                start = System.nanoTime();
                c.equal(SearchStatus.TIMEOUT, new SearchApiClient(http, searchDeadline, base + "/stall")
                        .search(FIXTURE, "test").status(), "Timeout after search headers");
                if (full) verifyElapsed(c, start, searchDeadline, "Search");
            } finally {
                server.stop(0);
                pool.shutdownNow();
            }
        }
    }

    private static void verifyElapsed(Checks c, long start, Duration deadline, String label) {
        long ms = Duration.ofNanos(System.nanoTime() - start).toMillis();
        System.out.println(label + " response deadline: " + ms + " ms");
        c.isTrue(ms >= deadline.toMillis() - 500 && ms < deadline.toMillis() + 5000,
                label + " stalled body deadline");
    }

    private static void send(HttpExchange exchange, byte[] payload, boolean chunks) throws IOException {
        try (exchange) {
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(200, chunks ? 0 : payload.length);
            exchange.getResponseBody().write(payload);
        }
    }
}

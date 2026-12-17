package mcassistant.probe;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import mcassistant.core.ApiOutcome;
import mcassistant.core.ApiResult;
import mcassistant.core.ChatApiClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** 用本机回环 HTTP 服务验证请求构造、状态映射、不跟随重定向与超时。 */
public final class HttpGroupTests {
    private static final String KEY = "sk-httpkey1234567890";

    private HttpGroupTests() {
    }

    public static void run(Checks checks) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> uri = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        AtomicInteger okHits = new AtomicInteger();
        AtomicInteger redirectHits = new AtomicInteger();

        server.createContext("/ok", exchange -> {
            okHits.incrementAndGet();
            method.set(exchange.getRequestMethod());
            uri.set(exchange.getRequestURI().toString());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 200, "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"模型回答\"}}]}");
        });
        server.createContext("/auth", exchange -> respond(exchange, 401, "{\"error\":\"invalid key\"}"));
        server.createContext("/limited", exchange -> respond(exchange, 429, "{}"));
        server.createContext("/forbidden", exchange -> respond(exchange, 403, "{}"));
        server.createContext("/redirect", exchange -> {
            redirectHits.incrementAndGet();
            exchange.getResponseHeaders().add("Location", "/ok");
            respond(exchange, 302, "{}");
        });
        server.createContext("/fail", exchange -> respond(exchange, 500, "{}"));
        server.createContext("/badjson", exchange -> respond(exchange, 200, "not-json"));
        server.createContext("/empty", exchange -> respond(exchange, 200, "{\"choices\":[{\"message\":{\"content\":\"\"}}]}"));
        server.createContext("/slow", exchange -> {
            try {
                Thread.sleep(1500L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            respond(exchange, 200, "{\"choices\":[{\"message\":{\"content\":\"太晚了\"}}]}");
        });
        server.start();
        int port = server.getAddress().getPort();
        String base = "http://127.0.0.1:" + port;

        try (HttpClient http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .build()) {
            // A cold Windows runner can take longer than the deliberate timeout case to start HTTP.
            ChatApiClient client = new ChatApiClient(http, Duration.ofSeconds(5), true);
            ApiResult ok = client.ask(base + "/ok", "test-model", KEY, "测试问题");
            checks.equal(ApiOutcome.SUCCESS, ok.outcome(), "200 正常响应应成功");
            checks.equal("模型回答", ok.answer(), "应解析出回答正文");
            checks.equal("POST", method.get(), "应使用 POST");
            checks.equal("Bearer " + KEY, authorization.get(), "认证应走 Authorization 头");
            checks.notContains(uri.get(), KEY, "URL 不应包含 Key");
            String captured = body.get();
            if (captured == null) {
                throw new AssertionError("Loopback server received no request body: " + ok.outcome());
            }
            JsonObject requestJson = JsonParser.parseString(captured).getAsJsonObject();
            checks.equal(2, requestJson.size(), "请求体只应有 model 与 messages");
            checks.isTrue(requestJson.has("model"), "请求体应含 model");
            checks.isTrue(requestJson.has("messages"), "请求体应含 messages");
            checks.isTrue(!requestJson.has("stream"), "请求体不应含 stream");
            var messages = requestJson.getAsJsonArray("messages");
            checks.equal(2, messages.size(), "普通问答只发送固定排版提示和原始问题");
            JsonObject instructions = messages.get(0).getAsJsonObject();
            checks.equal("system", instructions.get("role").getAsString(), "排版提示单独作为固定系统消息");
            checks.contains(instructions.get("content").getAsString(), "第一行直接给结论", "提示聊天栏短答格式");
            JsonObject message = messages.get(1).getAsJsonObject();
            checks.equal(2, message.size(), "消息只应有 role 与 content");
            checks.equal("user", message.get("role").getAsString(), "原始问题保持用户角色");
            checks.equal("测试问题", message.get("content").getAsString(), "应发送原始问题");
            checks.equal("test-model", requestJson.get("model").getAsString(), "应发送模型 ID");

            ApiResult safeQuery = client.ask(base + "/ok?api-version=2025-01-01", "test-model", KEY, "测试问题");
            checks.equal(ApiOutcome.SUCCESS, safeQuery.outcome(), "普通查询参数不影响请求");
            checks.equal("/ok?api-version=2025-01-01", uri.get(), "保留普通版本参数");
            int acceptsBefore = okHits.get();
            for (String path : new String[]{"/ok?api_key=synthetic-credential", "/ok?value=" + KEY}) {
                checks.equal(ApiOutcome.NOT_CONFIGURED, client.ask(base + path, "test-model", KEY, "测试").outcome(),
                        "URL 中出现认证参数或当前 Key 时应在发请求前拒绝");
            }
            checks.equal(acceptsBefore, okHits.get(), "不安全 URL 不应到达模拟服务");

            checks.equal(ApiOutcome.AUTH, client.ask(base + "/auth", "test-model", KEY, "测试").outcome(),
                    "401 应映射为认证失败");
            checks.equal(ApiOutcome.AUTH, client.ask(base + "/forbidden", "test-model", KEY, "test").outcome(),
                    "403 authentication failed");
            checks.equal(ApiOutcome.RATE_LIMIT, client.plan(base + "/limited", "test-model", KEY, "test", "time", false).outcome(),
                    "429 during planning must not trigger tool fallback");
            int okBefore = okHits.get();
            checks.equal(ApiOutcome.REDIRECT, client.ask(base + "/redirect", "test-model", KEY, "测试").outcome(),
                    "3xx 应映射为重定向");
            checks.equal(1, redirectHits.get(), "只应访问一次重定向源");
            checks.equal(okBefore, okHits.get(), "不应跟随重定向");
            checks.equal(ApiOutcome.SERVER_ERROR, client.ask(base + "/fail", "test-model", KEY, "测试").outcome(),
                    "500 应映射为服务端异常");
            checks.equal(ApiOutcome.INVALID_RESPONSE, client.ask(base + "/badjson", "test-model", KEY, "测试").outcome(),
                    "坏 JSON 应映射为响应格式无法识别");
            checks.equal(ApiOutcome.INVALID_RESPONSE, client.ask(base + "/empty", "test-model", KEY, "测试").outcome(),
                    "空回答应映射为响应格式无法识别");
            ChatApiClient shortDeadline = new ChatApiClient(http, Duration.ofMillis(400), true);
            checks.equal(ApiOutcome.TIMEOUT, shortDeadline.ask(base + "/slow", "test-model", KEY, "测试").outcome(),
                    "超时应映射为请求超时");

            checks.equal(ApiOutcome.NOT_CONFIGURED, client.ask("http://example.com/x", "test-model", KEY, "测试").outcome(),
                    "非回环 http 端点应被拒绝");
            checks.equal(ApiOutcome.NOT_CONFIGURED, client.ask(base + "/ok", "test-model", "", "测试").outcome(),
                    "缺少 Key 应被拒绝");
            checks.equal(ApiOutcome.NETWORK, client.ask("http://127.0.0.1:1/ok", "test-model", KEY, "测试").outcome(),
                    "连接失败应映射为网络错误");
        } finally {
            server.stop(0);
        }
    }

    private static void respond(HttpExchange exchange, int status, String payload) throws IOException {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}

package mcassistant.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 单次非流式 OpenAI 兼容 Chat Completions 调用。
 * 只发送模型 ID 与通过检查的问题；认证走请求头；不跟随重定向；应用层不自动重试。
 */
public final class ChatApiClient implements ChatClient {
    public static final int MAX_RESPONSE_BYTES = 1 << 20;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final HttpClient http;
    private final Duration requestTimeout;
    private final boolean allowInsecureLoopback;

    public ChatApiClient() {
        this(HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build(), REQUEST_TIMEOUT, false);
    }

    /** 测试用：可指定请求超时；{@code allowInsecureLoopback} 仅允许 127.0.0.1/localhost 的 http，供离线测试。 */
    public ChatApiClient(HttpClient http, Duration requestTimeout, boolean allowInsecureLoopback) {
        this.http = http;
        this.requestTimeout = requestTimeout;
        this.allowInsecureLoopback = allowInsecureLoopback;
    }

    /** 阻塞调用，必须在后台线程执行。 */
    @Override
    public ApiResult ask(String endpoint, String model, String apiKey, String question) {
        if (AssistantSettings.endpointError(endpoint, apiKey, allowInsecureLoopback) != null
                || AssistantSettings.modelError(model) != null
                || apiKey == null || apiKey.isBlank()
                || question == null || question.isBlank()) {
            return ApiResult.failure(ApiOutcome.NOT_CONFIGURED);
        }
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(endpoint.strip()))
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey.strip())
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody(model, question), StandardCharsets.UTF_8))
                    .build();
        } catch (IllegalArgumentException e) {
            return ApiResult.failure(ApiOutcome.NOT_CONFIGURED);
        }
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            return ApiResult.failure(ApiOutcome.TIMEOUT);
        } catch (IOException e) {
            return ApiResult.failure(ApiOutcome.NETWORK);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ApiResult.failure(ApiOutcome.NETWORK);
        }
        int status = response.statusCode();
        if (status >= 300 && status < 400) {
            return ApiResult.failure(ApiOutcome.REDIRECT);
        }
        String body = response.body() == null ? "" : response.body();
        if (body.length() > MAX_RESPONSE_BYTES) {
            return ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
        }
        if (status == 401 || status == 403) {
            return ApiResult.failure(ApiOutcome.AUTH);
        }
        if (status == 429) {
            return ApiResult.failure(ApiOutcome.RATE_LIMIT);
        }
        if (status >= 500) {
            return ApiResult.failure(ApiOutcome.SERVER_ERROR);
        }
        if (status != 200) {
            return ApiResult.failure(ApiOutcome.HTTP_ERROR);
        }
        String answer = parseAnswer(body);
        if (answer == null || answer.isBlank()) {
            return ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
        }
        return ApiResult.success(answer);
    }

    /** 请求体只含 model 与 messages，且不带 stream 字段。 */
    static String requestBody(String model, String question) {
        JsonObject message = new JsonObject();
        message.addProperty("role", "user");
        message.addProperty("content", question);
        JsonArray messages = new JsonArray();
        messages.add(message);
        JsonObject body = new JsonObject();
        body.addProperty("model", model.strip());
        body.add("messages", messages);
        return body.toString();
    }

    /** 只接受 choices[0].message.content 为非空字符串的响应。 */
    static String parseAnswer(String body) {
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) {
                return null;
            }
            JsonElement choicesElement = root.getAsJsonObject().get("choices");
            if (choicesElement == null || !choicesElement.isJsonArray()) {
                return null;
            }
            JsonArray choices = choicesElement.getAsJsonArray();
            if (choices.isEmpty() || !choices.get(0).isJsonObject()) {
                return null;
            }
            JsonElement messageElement = choices.get(0).getAsJsonObject().get("message");
            if (messageElement == null || !messageElement.isJsonObject()) {
                return null;
            }
            JsonElement content = messageElement.getAsJsonObject().get("content");
            if (content == null || !content.isJsonPrimitive() || !content.getAsJsonPrimitive().isString()) {
                return null;
            }
            return content.getAsString();
        } catch (RuntimeException e) {
            return null;
        }
    }
}

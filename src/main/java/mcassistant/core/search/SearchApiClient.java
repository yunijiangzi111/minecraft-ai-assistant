package mcassistant.core.search;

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
import java.util.ArrayList;
import java.util.List;

/**
 * DeepSeek Search API 客户端：固定端点、单次调用、只发关键词与结果数上限。
 *
 * <p>请求体只有 {@code query} 与 {@code count}（固定 5），省略原始问题、游戏上下文、历史与定位参数；
 * 认证只走请求头；不跟随重定向；应用层不自动重试。
 */
public final class SearchApiClient implements SearchClient {

    public static final String ENDPOINT = "https://api.deepseek.com/v1/tools/search";
    public static final int COUNT = 5;
    public static final int MAX_QUERY_CHARS = 128;
    private static final int MAX_RESPONSE_BYTES = 1 << 20;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);

    private final HttpClient http;
    private final Duration requestTimeout;
    private final String endpoint;

    public SearchApiClient() {
        this(HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build(), REQUEST_TIMEOUT, ENDPOINT);
    }

    /** 测试用：可换成 127.0.0.1 的本地服务并缩短超时；正式路径始终用 {@link #ENDPOINT}。 */
    public SearchApiClient(HttpClient http, Duration requestTimeout, String endpoint) {
        this.http = http;
        this.requestTimeout = requestTimeout;
        this.endpoint = endpoint;
    }

    /** 阻塞调用，必须在后台线程执行。 */
    @Override
    public SearchResult search(String apiKey, String query) {
        if (apiKey == null || apiKey.isBlank()) {
            return SearchResult.failure(SearchStatus.NOT_CONFIGURED);
        }
        String clean = query == null ? "" : query.strip();
        if (clean.isEmpty() || clean.length() > MAX_QUERY_CHARS
                || clean.indexOf('§') >= 0 || clean.chars().anyMatch(Character::isISOControl)) {
            return SearchResult.failure(SearchStatus.INVALID_QUERY);
        }
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + apiKey.strip())
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody(clean), StandardCharsets.UTF_8))
                    .build();
        } catch (IllegalArgumentException e) {
            return SearchResult.failure(SearchStatus.NOT_CONFIGURED);
        }
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            return SearchResult.failure(SearchStatus.TIMEOUT);
        } catch (IOException e) {
            return SearchResult.failure(SearchStatus.NETWORK);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return SearchResult.failure(SearchStatus.NETWORK);
        }
        int status = response.statusCode();
        if (status >= 300 && status < 400) {
            return SearchResult.failure(SearchStatus.REDIRECT);
        }
        String body = response.body() == null ? "" : response.body();
        if (body.length() > MAX_RESPONSE_BYTES) {
            return SearchResult.failure(SearchStatus.INVALID_RESPONSE);
        }
        if (status == 401 || status == 403) {
            return SearchResult.failure(SearchStatus.AUTH);
        }
        if (status == 402) {
            return SearchResult.failure(SearchStatus.BALANCE);
        }
        if (status == 429) {
            return SearchResult.failure(SearchStatus.RATE_LIMIT);
        }
        if (status == 400 || status == 404 || status == 413) {
            return SearchResult.failure(SearchStatus.BAD_REQUEST);
        }
        if (status >= 500) {
            return SearchResult.failure(SearchStatus.SERVER_ERROR);
        }
        if (status != 200) {
            return SearchResult.failure(SearchStatus.HTTP_ERROR);
        }
        List<SearchHit> hits = parseResults(body);
        if (hits == null) {
            return SearchResult.failure(SearchStatus.INVALID_RESPONSE);
        }
        return SearchResult.success(hits);
    }

    /** 请求体只有 query 与 count；固定结果上限。 */
    static String requestBody(String query) {
        JsonObject body = new JsonObject();
        body.addProperty("query", query);
        body.addProperty("count", COUNT);
        return body.toString();
    }

    /** @return 解析出的条目；结构不对时返回 {@code null}（与「结构对但没有结果」区分） */
    static List<SearchHit> parseResults(String body) {
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) {
                return null;
            }
            JsonElement resultsElement = root.getAsJsonObject().get("results");
            if (resultsElement == null || !resultsElement.isJsonArray()) {
                return null;
            }
            JsonArray results = resultsElement.getAsJsonArray();
            List<SearchHit> hits = new ArrayList<>();
            for (JsonElement element : results) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject item = element.getAsJsonObject();
                String title = string(item, "title", "");
                String url = string(item, "url", "");
                String snippet = string(item, "snippet", "");
                if (snippet.isEmpty()) {
                    snippet = string(item, "summary", "");
                }
                hits.add(new SearchHit(title, url, snippet));
                if (hits.size() >= COUNT) {
                    break;
                }
            }
            return hits;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String string(JsonObject object, String key, String fallback) {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            return fallback;
        }
        return element.getAsString();
    }
}

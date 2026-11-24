package mcassistant.core.search;

/**
 * 搜索客户端接口：固定端点、单次调用、阻塞执行（调用方放后台线程）。
 */
@FunctionalInterface
public interface SearchClient {
    SearchResult search(String apiKey, String query);
}

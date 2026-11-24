package mcassistant.core.search;

import java.util.List;

/**
 * 一次搜索的结果。
 *
 * @param status 类别；只有 SUCCESS 时 {@code hits} 非空
 * @param hits   按服务返回顺序排列（不重排，保持可对照）
 */
public record SearchResult(SearchStatus status, List<SearchHit> hits) {

    public SearchResult {
        hits = hits == null ? List.of() : List.copyOf(hits);
    }

    public static SearchResult success(List<SearchHit> hits) {
        return hits == null || hits.isEmpty()
                ? new SearchResult(SearchStatus.EMPTY, List.of())
                : new SearchResult(SearchStatus.SUCCESS, hits);
    }

    public static SearchResult failure(SearchStatus status) {
        return new SearchResult(status, List.of());
    }
}

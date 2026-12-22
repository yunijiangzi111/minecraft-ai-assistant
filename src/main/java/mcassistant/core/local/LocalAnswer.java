package mcassistant.core.local;

import java.util.List;

/**
 * 本地数据能直接回答的内容。
 *
 * @param lines             每行一段，公开问答时按聊天长度切块
 * @param links             仅供本地配方翻页和查询的按钮
 * @param unavailableReason 有本地入口但数据不够时的说明；此时不发任何请求，也不公开
 */
public record LocalAnswer(List<String> lines, String unavailableReason, List<RecipeQuery.Link> links,
                          RecipeQuery view) {
    public LocalAnswer(List<String> lines, String reason, List<RecipeQuery.Link> links) {
        this(lines, reason, links, null);
    }

    public static LocalAnswer deferred(RecipeQuery query) {
        return new LocalAnswer(List.of(), null, List.of(), query);
    }

    public LocalAnswer withView(RecipeQuery query) {
        return new LocalAnswer(lines, unavailableReason, links, query);
    }

    public LocalAnswer(List<String> lines, String unavailableReason) {
        this(lines, unavailableReason, List.of());
    }

    public LocalAnswer {
        links = List.copyOf(links);
        lines = lines == null ? List.of() : List.copyOf(lines);
    }

    public static LocalAnswer of(List<String> lines) {
        return new LocalAnswer(lines, null);
    }

    public static LocalAnswer unavailable(String reason) {
        return new LocalAnswer(List.of(), reason);
    }

    public boolean isAvailable() {
        return unavailableReason == null && !lines.isEmpty();
    }
}

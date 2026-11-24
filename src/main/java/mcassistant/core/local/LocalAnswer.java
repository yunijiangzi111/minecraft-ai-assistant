package mcassistant.core.local;

import java.util.List;

/**
 * 本地数据能直接回答的内容。
 *
 * @param lines             可直接公开的多行答案（每行一段，发布时按聊天长度切块）
 * @param unavailableReason 有本地入口但数据不够时的说明；此时不发任何请求，也不公开
 */
public record LocalAnswer(List<String> lines, String unavailableReason) {

    public LocalAnswer {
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

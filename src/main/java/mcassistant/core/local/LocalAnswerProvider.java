package mcassistant.core.local;

/**
 * 本地数据查询入口。由 Minecraft 层实现（读主手物品与运行时配方），查询本身不联网。
 */
@FunctionalInterface
public interface LocalAnswerProvider {
    /**
     * @return 识别为本地入口时的结果；不是本地入口时返回 {@code null}
     */
    LocalAnswer answer(String question);
}

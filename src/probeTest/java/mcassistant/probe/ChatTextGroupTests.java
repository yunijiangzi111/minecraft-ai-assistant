package mcassistant.probe;

import mcassistant.core.ChatText;

import java.util.List;

/** 回答压行与分块。 */
public final class ChatTextGroupTests {
    private ChatTextGroupTests() {
    }

    public static void run(Checks checks) {
        checks.equal("a b c", ChatText.flatten("a\nb\tc"), "换行与制表符应压成空格");
        checks.equal("多行 内容", ChatText.flatten("多行\n\n  内容  "), "多余空白应压成一个");
        checks.equal("", ChatText.flatten(null), "null 应返回空串");

        List<String> chunks = ChatText.chunks("字".repeat(600));
        checks.equal(4, chunks.size(), "600 字应分成 4 块");
        for (String chunk : chunks) {
            checks.isTrue(chunk.length() <= ChatText.MAX_LINE_CHARS, "每块不应超过 " + ChatText.MAX_LINE_CHARS + " 字");
        }
        checks.isTrue(!chunks.get(chunks.size() - 1).endsWith("…"), "能完整装下时不应加省略号");

        List<String> truncated = ChatText.chunks("字".repeat(2000));
        checks.equal(ChatText.MAX_CHUNKS, truncated.size(), "超长回答应被截到最大块数");
        checks.isTrue(truncated.get(truncated.size() - 1).endsWith("…"), "被截断时最后一块应带省略号");

        String emoji = "a".repeat(179) + "\uD83D\uDE00" + "b".repeat(200);
        List<String> safe = ChatText.chunks(emoji);
        for (String chunk : safe) {
            for (int i = 0; i < chunk.length(); i++) {
                char c = chunk.charAt(i);
                boolean validSurrogate = !Character.isLowSurrogate(c) || (i > 0 && Character.isHighSurrogate(chunk.charAt(i - 1)));
                checks.isTrue(validSurrogate, "分块不应拆开代理对");
            }
        }
        checks.isTrue(safe.size() >= 2, "长文本应分块");
        checks.equal(0, ChatText.chunks("   ").size(), "全空白应返回空列表");

        String reply = ChatText.plainReply("### 对门\r\n\r\n主世界 **X、Z 除以 8**。\n"
                + "- 在 `X/8, Z/8` 建门\n2. 进出各测一次\n```text\n(100, 64, -150)\n```\n---");
        checks.equal("对门\n主世界 X、Z 除以 8。\n• 在 X/8, Z/8 建门\n2. 进出各测一次\n(100, 64, -150)", reply,
                "标题、步骤和示例保留断行，清掉 Markdown 标记");
        checks.equal(List.of("[AI #7 回复] " + reply), ChatText.replyLines(7, reply, false),
                "本机回复是带换行的一条聊天组件");
        checks.equal(List.of("[AI #7 回复] 对门", "[AI #7] 主世界 X、Z 除以 8。", "[AI #7] • 在 X/8, Z/8 建门",
                        "[AI #7] 2. 进出各测一次 (100, 64, -150)"), ChatText.replyLines(7, reply, true),
                "公开回复保留主要段落，剩余内容合并到最后一条普通聊天消息");
        List<String> longReply = ChatText.replyLines(7, "开头\n第二行\n第三行\n" + "🌍".repeat(200), true);
        checks.equal(4, longReply.size(), "普通聊天最多公开四条回复");
        checks.isTrue(longReply.getLast().endsWith("🌍…"), "超长公开回复截断时保留完整字符并标记");
        checks.equal("模组 ID create:gear_box 与星号 3 * 4", ChatText.plainReply("模组 ID create:gear_box 与星号 3 * 4"),
                "保留 ID 和算式中的符号");
        checks.equal("文字 c", ChatText.plainReply("文字\u0001§c"), "清掉游戏格式符和控制符");
    }
}

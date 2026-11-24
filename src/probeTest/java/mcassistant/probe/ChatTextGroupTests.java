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
    }
}

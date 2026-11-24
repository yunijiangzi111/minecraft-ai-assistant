package mcassistant.core;

import java.util.ArrayList;
import java.util.List;

/** 把模型回答压成安全的聊天行：单行、去控制符、限长、可分块。 */
public final class ChatText {
    public static final int MAX_LINE_CHARS = 180;
    public static final int MAX_CHUNKS = 4;

    private ChatText() {
    }

    /** 控制符与换行统一变空格，连续空白压成一个，去掉首尾空白。 */
    public static String flatten(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder(raw.length());
        boolean pendingSpace = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (Character.isISOControl(c) || Character.isWhitespace(c)) {
                pendingSpace = builder.length() > 0;
                continue;
            }
            if (pendingSpace) {
                builder.append(' ');
                pendingSpace = false;
            }
            builder.append(c);
        }
        return builder.toString().strip();
    }

    /** 按 {@link #MAX_LINE_CHARS} 分块，最多 {@link #MAX_CHUNKS} 块；截断时在最后一块加省略号。 */
    public static List<String> chunks(String raw) {
        return chunks(raw, MAX_LINE_CHARS, MAX_CHUNKS);
    }

    public static List<String> chunks(String raw, int maxChars, int maxChunks) {
        String flat = flatten(raw);
        List<String> out = new ArrayList<>();
        if (flat.isEmpty()) {
            return out;
        }
        int start = 0;
        while (start < flat.length() && out.size() < maxChunks) {
            int end = Math.min(flat.length(), start + maxChars);
            if (end < flat.length() && Character.isLowSurrogate(flat.charAt(end))) {
                end--;
            }
            if (end <= start) {
                end = Math.min(flat.length(), start + 1);
            }
            String piece = flat.substring(start, end).strip();
            if (!piece.isEmpty()) {
                out.add(piece);
            }
            start = end;
            while (start < flat.length() && flat.charAt(start) == ' ') {
                start++;
            }
        }
        if (start < flat.length() && !out.isEmpty()) {
            String last = out.get(out.size() - 1);
            int cut = last.length();
            if (cut > 1 && Character.isLowSurrogate(last.charAt(cut - 1))) {
                cut--;
            }
            out.set(out.size() - 1, last.substring(0, Math.max(0, cut - 1)).stripTrailing() + "…");
        }
        return out;
    }
}

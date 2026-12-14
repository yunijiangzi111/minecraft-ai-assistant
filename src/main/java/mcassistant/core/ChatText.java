package mcassistant.core;

import static mcassistant.core.Messages.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** 整理 Minecraft 聊天中的文本及其长度。 */
public final class ChatText {
    public static final int MAX_LINE_CHARS = 180;
    public static final int MAX_CHUNKS = 4;
    private static final int MAX_LOCAL_LINES = 12;
    private static final int MAX_REPLY_CHARS = MAX_CHUNKS * MAX_LINE_CHARS;
    private static final Pattern FENCE = Pattern.compile("^(?:`{3,}|~{3,}).*$");
    private static final Pattern HEADING = Pattern.compile("^#{1,6} +");
    private static final Pattern BULLET = Pattern.compile("^[-*+] +");
    private static final Pattern DIVIDER = Pattern.compile("^(?:-{3,}|\\*{3,}|_{3,})$");
    private static final Pattern STAR_EMPHASIS = Pattern.compile("(?<!\\*)(\\*{1,3})([^* ](?:[^*]*[^* ])?)\\1(?!\\*)");
    private static final Pattern UNDERSCORE_EMPHASIS = Pattern.compile("(?<!\\w)(_{2,3})([^_ ](?:[^_]*[^_ ])?)\\1(?!\\w)");
    private static final Pattern INLINE_CODE = Pattern.compile("(?<!`)(`++)([^`]+)\\1(?!`)");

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

    /** 保留标题、段落和步骤的断行，清掉聊天栏无法渲染的常见 Markdown 标记。 */
    public static String plainReply(String raw) {
        if (raw == null) {
            return "";
        }
        List<String> lines = new ArrayList<>();
        boolean fenced = false;
        for (String rawLine : raw.split("\\R")) {
            String line = flatten(rawLine.replace('§', ' '));
            if (FENCE.matcher(line).matches()) {
                fenced = !fenced;
                continue;
            }
            if (!fenced) {
                if (DIVIDER.matcher(line).matches()) {
                    continue;
                }
                line = HEADING.matcher(line).replaceFirst("");
                line = BULLET.matcher(line).replaceFirst("• ");
                line = INLINE_CODE.matcher(line).replaceAll("$2");
                line = STAR_EMPHASIS.matcher(line).replaceAll("$2");
                line = UNDERSCORE_EMPHASIS.matcher(line).replaceAll("$2");
            }
            if (!line.isEmpty()) {
                lines.add(line);
            }
        }
        return String.join("\n", lines);
    }

    static String privateBody(String text) {
        String[] lines = text.split("\n", MAX_LOCAL_LINES + 1);
        String body = String.join("\n", List.of(lines).subList(0, Math.min(lines.length, MAX_LOCAL_LINES)));
        if (body.length() > MAX_REPLY_CHARS || lines.length > MAX_LOCAL_LINES) {
            body = abbreviate(body, MAX_REPLY_CHARS);
        }
        return body;
    }

    /** 本机保留段落；公开聊天每条只允许一行，并保留简短的续行标记。 */
    public static List<String> replyLines(int id, String text, boolean shared) {
        if (text.isEmpty()) {
            return List.of();
        }
        String prefix = "[AI #" + id + tr(" 回复] ", " Reply] ");
        if (!shared) {
            return List.of(prefix + privateBody(text));
        }
        List<String> lines = new ArrayList<>();
        String remaining = text;
        while (!remaining.isEmpty() && lines.size() < MAX_CHUNKS) {
            if (lines.size() == MAX_CHUNKS - 1) {
                remaining = flatten(remaining);
            }
            int newline = remaining.indexOf('\n');
            int end = newline < 0 ? remaining.length() : newline;
            if (end > MAX_LINE_CHARS) {
                end = lines.size() == MAX_CHUNKS - 1
                        ? codePointBoundary(remaining, MAX_LINE_CHARS) : replyBreak(remaining, MAX_LINE_CHARS);
            }
            String line = remaining.substring(0, end).stripTrailing();
            remaining = remaining.substring(end).stripLeading();
            if (lines.size() == MAX_CHUNKS - 1 && !remaining.isEmpty()) {
                line = abbreviate(line, MAX_LINE_CHARS);
            }
            lines.add((lines.isEmpty() ? prefix : "[AI #" + id + "] ") + line);
        }
        return lines;
    }

    private static int replyBreak(String text, int limit) {
        for (int i = limit - 1; i >= limit * 2 / 3; i--) {
            if ("。！？；.!?;，、, ".indexOf(text.charAt(i)) >= 0) {
                return i + 1;
            }
        }
        return codePointBoundary(text, limit);
    }

    private static String abbreviate(String text, int limit) {
        int end = codePointBoundary(text, Math.min(text.length(), limit - 1));
        return text.substring(0, end).stripTrailing() + "…";
    }

    private static int codePointBoundary(String text, int end) {
        return end < text.length() && Character.isLowSurrogate(text.charAt(end)) ? end - 1 : end;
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

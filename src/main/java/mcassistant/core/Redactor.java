package mcassistant.core;

import static mcassistant.core.Messages.tr;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 公开前的敏感内容检查与遮盖。
 * 只处理「已知密钥、带凭据的链接、明确的敏感字段」，不尝试猜测普通文本。
 */
public final class Redactor {
    public static final String HIDDEN = "[已隐藏]";
    public static final String HIDDEN_KEY = "[已隐藏密钥]";

    private static final Pattern CREDENTIAL_URL =
            Pattern.compile("(?i)\\b[a-z][a-z0-9+.-]*://[^\\s/?#@]+@[^\\s]+");
    private static final Pattern BEARER =
            Pattern.compile("(?i)\\bbearer\\s+[A-Za-z0-9._~+/=-]{8,}");
    private static final Pattern SK_LIKE_KEY =
            Pattern.compile("\\bsk-[A-Za-z0-9_-]{8,}");
    private static final Pattern GOOGLE_KEY =
            Pattern.compile("\\bAIza[A-Za-z0-9_-]{35}");
    private static final String FIELD_NAME =
            "api[_-]?key|(?:api[_-]?|client[_-]?)?secret|(?:access[_-]?|auth[_-]?|refresh[_-]?)?token"
                    + "|password|passwd|authorization|(?:x-amz-)?signature|subscription[_-]?key";
    private static final Pattern SENSITIVE_FIELD = Pattern.compile(
            "(?i)\\b(" + FIELD_NAME + ")\\b[\"']?\\s*[:=]\\s*(?:(?:basic|bearer)\\s+)?"
                    + "(?:\"(?:[^\"\\\\]++|\\\\.)*+\"?|'(?:[^'\\\\]++|\\\\.)*+'?|\\S+)");
    private static final Pattern KEY_QUERY_PARAM =
            Pattern.compile("(?i)([?&#;])(" + FIELD_NAME + "|key|sig)=[^&\\s]+");
    private static final Pattern ACCOUNT_COMMAND =
            Pattern.compile("(?i)(?<!\\S)/(?:login|register|changepassword)\\s+\\S.*");

    /** 遮盖前能识别出已知密钥本身时，过短的密钥不做文本替换，交由 {@link #hasSensitive} 拦截。 */
    private static final int MIN_REPLACE_KEY_CHARS = 8;

    private Redactor() {
    }

    public static boolean hasSensitive(String text, String knownKey) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        if (knownKey != null && !knownKey.isEmpty() && text.contains(knownKey)) {
            return true;
        }
        return ACCOUNT_COMMAND.matcher(text).find()
                || CREDENTIAL_URL.matcher(text).find()
                || BEARER.matcher(text).find()
                || SK_LIKE_KEY.matcher(text).find()
                || GOOGLE_KEY.matcher(text).find()
                || SENSITIVE_FIELD.matcher(text).find()
                || KEY_QUERY_PARAM.matcher(text).find();
    }

    public static boolean hasSensitive(String text, String modelKey, String searchKey) {
        return hasSensitive(text, modelKey)
                || (text != null && searchKey != null && !searchKey.isEmpty() && text.contains(searchKey));
    }

    /** Redacts both credentials before the text is shortened or shared. */
    public static String scrubForSharing(String text, String modelKey, String searchKey) {
        String out = text == null ? "" : text;
        if (modelKey != null && searchKey != null && searchKey.length() > modelKey.length()) {
            out = scrubKnownKey(out, searchKey);
            return scrub(scrubKnownKey(out, modelKey), null);
        }
        out = scrubKnownKey(out, modelKey);
        return scrub(scrubKnownKey(out, searchKey), null);
    }

    private static String scrubKnownKey(String text, String key) {
        return key == null || key.isEmpty() ? text : text.replace(key, tr(HIDDEN_KEY, "[key hidden]"));
    }

    /** 遮盖可识别的敏感片段；短于阈值的已知密钥不替换，由调用方判断是否需要停止公开。 */
    public static String scrub(String text, String knownKey) {
        if (text == null) {
            return "";
        }
        String out = text;
        if (knownKey != null && knownKey.length() >= MIN_REPLACE_KEY_CHARS) {
            out = out.replace(knownKey, tr(HIDDEN_KEY, "[key hidden]"));
        }
        out = replaceAll(out, ACCOUNT_COMMAND, tr(HIDDEN, "[hidden]"));
        out = replaceAll(out, CREDENTIAL_URL, tr("[已隐藏链接凭据]", "[URL credentials hidden]"));
        out = replaceAll(out, BEARER, "Bearer " + tr(HIDDEN, "[hidden]"));
        out = replaceAll(out, GOOGLE_KEY, tr(HIDDEN_KEY, "[key hidden]"));
        out = replaceAll(out, SK_LIKE_KEY, "sk-" + tr(HIDDEN, "[hidden]"));
        out = KEY_QUERY_PARAM.matcher(out)
                .replaceAll(m -> Matcher.quoteReplacement(m.group(1) + m.group(2) + "=" + tr(HIDDEN, "[hidden]")));
        String last = out;
        Matcher field = SENSITIVE_FIELD.matcher(last);
        StringBuilder builder = new StringBuilder();
        while (field.find()) {
            field.appendReplacement(builder, Matcher.quoteReplacement(field.group(1) + "=" + tr(HIDDEN, "[hidden]")));
        }
        field.appendTail(builder);
        return builder.toString();
    }

    private static String replaceAll(String input, Pattern pattern, String replacement) {
        return pattern.matcher(input).replaceAll(Matcher.quoteReplacement(replacement));
    }
}

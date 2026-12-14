package mcassistant.core.search;

import static mcassistant.core.Messages.tr;

import mcassistant.core.ChatText;
import mcassistant.core.Redactor;

import java.net.URI;

/**
 * 搜索命中的一条结构化结果。
 *
 * @param title   标题
 * @param url     来源链接（只接受 http/https 且不含 userinfo）
 * @param snippet 摘要
 */
public record SearchHit(String title, String url, String snippet) {

    public static final int MAX_TITLE_CHARS = 80;
    public static final int MAX_SNIPPET_CHARS = 180;

    public SearchHit {
        title = title == null ? "" : title.strip();
        url = url == null ? "" : url.strip();
        snippet = snippet == null ? "" : snippet.strip();
    }

    /** 只把可安全公开的链接交给玩家；带凭据或非常规协议的链接直接丢弃。 */
    public String publicUrl() {
        if (url.isEmpty()) {
            return "";
        }
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
                return "";
            }
            if (uri.getRawAuthority() == null || uri.getHost() == null || uri.getRawUserInfo() != null) {
                return "";
            }
            return url;
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    SearchHit forSharing(String modelKey, String searchKey) {
        String safeUrl = publicUrl();
        if (!safeUrl.isEmpty()) {
            URI parsed = URI.create(safeUrl);
            if (Redactor.hasSensitive(safeUrl, modelKey, searchKey)
                    || Redactor.hasSensitive(parsed.getSchemeSpecificPart(), modelKey, searchKey)
                    || (parsed.getFragment() != null && Redactor.hasSensitive("#" + parsed.getFragment(), modelKey, searchKey))) {
                safeUrl = "";
            }
        }
        String safeTitle = ChatText.flatten(Redactor.scrubForSharing(title, modelKey, searchKey));
        String safeSnippet = ChatText.flatten(Redactor.scrubForSharing(snippet, modelKey, searchKey));
        return new SearchHit(clamp(safeTitle, MAX_TITLE_CHARS, tr("无标题", "Untitled")), safeUrl,
                clamp(safeSnippet, MAX_SNIPPET_CHARS, ""));
    }

    private static String clamp(String flat, int max, String fallback) {
        if (flat.isEmpty()) {
            return fallback;
        }
        if (flat.length() <= max) {
            return flat;
        }
        int end = Character.isLowSurrogate(flat.charAt(max)) ? max - 1 : max;
        return flat.substring(0, end) + "…";
    }
}

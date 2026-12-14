package mcassistant.core.search;

import static mcassistant.core.Messages.tr;

/**
 * 一次搜索的类别。公开聊天里只出现固定短句，不带服务端原始 message。
 */
public enum SearchStatus {
    SUCCESS("成功", "Success"),
    EMPTY("没有找到相关结果", "No relevant results"),
    NOT_CONFIGURED("尚未配置搜索 Key", "No search key configured"),
    INVALID_QUERY("搜索词不合法", "Invalid search query"),
    RESPONSE_TOO_LARGE("搜索响应超过 1 MiB，已停止接收", "Search response exceeds 1 MiB"),
    TIMEOUT("搜索超时", "Search timed out"),
    AUTH("搜索 Key 无效或已过期", "Search key invalid or expired"),
    BALANCE("搜索账户余额不足", "Insufficient search balance"),
    RATE_LIMIT("搜索请求过于频繁", "Too many searches"),
    BAD_REQUEST("搜索请求被拒绝", "Search request rejected"),
    SERVER_ERROR("搜索服务异常", "Search service error"),
    HTTP_ERROR("搜索服务返回异常状态", "Unexpected search HTTP status"),
    NETWORK("网络连接失败", "Network error"),
    REDIRECT("搜索服务返回重定向，已拒绝跟随", "Search redirect blocked"),
    INVALID_RESPONSE("搜索响应格式无法识别", "Invalid search response"),
    UNSAFE_CONTENT("结果包含敏感内容，已隐藏", "Sensitive results hidden");

    private final String publicText;
    private final String englishText;

    SearchStatus(String publicText, String englishText) {
        this.englishText = englishText;
        this.publicText = publicText;
    }

    public String publicText() {
        return tr(publicText, englishText);
    }

    public String code() {
        return name();
    }
}

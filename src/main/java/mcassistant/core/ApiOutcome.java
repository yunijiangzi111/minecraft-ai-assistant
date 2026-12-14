package mcassistant.core;

import static mcassistant.core.Messages.tr;

/** 一次模型请求的最终类别。公开聊天只允许出现 {@link #publicText()}，诊断只允许出现 {@link #code()}。 */
public enum ApiOutcome {
    SUCCESS("SUCCESS", "成功", "Success"),
    RESPONSE_TOO_LARGE("RESPONSE_TOO_LARGE", "响应超过 1 MiB，已停止接收", "Response exceeds 1 MiB"),
    TIMEOUT("TIMEOUT", "请求超时", "Request timed out"),
    AUTH("AUTH", "认证失败", "Authentication failed"),
    RATE_LIMIT("RATE_LIMIT", "请求过于频繁", "Too many requests"),
    SERVER_ERROR("SERVER_ERROR", "服务端异常", "Server error"),
    HTTP_ERROR("HTTP_ERROR", "服务返回异常状态", "Unexpected HTTP status"),
    NETWORK("NETWORK", "网络连接失败", "Network error"),
    TOOL_UNAVAILABLE("TOOL_UNAVAILABLE", "当前接口未接受操作提案工具，可以手动输入游戏指令", "This API did not accept the tool. Try a manual command."),
    REDIRECT("REDIRECT", "服务端返回重定向，已拒绝跟随", "Redirect blocked"),
    INVALID_RESPONSE("INVALID_RESPONSE", "响应格式无法识别", "Invalid response"),
    UNSAFE_CONTENT("UNSAFE_CONTENT", "回答含敏感内容，已隐藏", "Sensitive answer hidden"),
    NOT_CONFIGURED("NOT_CONFIGURED", "尚未完成配置", "Not configured");

    private final String code;
    private final String publicText;
    private final String englishText;

    ApiOutcome(String code, String publicText, String englishText) {
        this.englishText = englishText;
        this.code = code;
        this.publicText = publicText;
    }

    /** 写进诊断日志的固定类别名，不含正文。 */
    public String code() {
        return code;
    }

    /** 失败时允许公开的固定短句。 */
    public String publicText() {
        return tr(publicText, englishText);
    }
}

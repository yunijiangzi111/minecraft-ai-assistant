package mcassistant.core;

/** 一次模型请求的最终类别。公开聊天只允许出现 {@link #publicText()}，诊断只允许出现 {@link #code()}。 */
public enum ApiOutcome {
    SUCCESS("SUCCESS", "成功"),
    TIMEOUT("TIMEOUT", "请求超时"),
    AUTH("AUTH", "认证失败"),
    RATE_LIMIT("RATE_LIMIT", "请求过于频繁"),
    SERVER_ERROR("SERVER_ERROR", "服务端异常"),
    HTTP_ERROR("HTTP_ERROR", "服务返回异常状态"),
    NETWORK("NETWORK", "网络连接失败"),
    TOOL_UNAVAILABLE("TOOL_UNAVAILABLE", "当前接口未接受操作提案工具，可以手动输入游戏指令"),
    REDIRECT("REDIRECT", "服务端返回重定向，已拒绝跟随"),
    INVALID_RESPONSE("INVALID_RESPONSE", "响应格式无法识别"),
    UNSAFE_CONTENT("UNSAFE_CONTENT", "回答含敏感内容，已隐藏"),
    NOT_CONFIGURED("NOT_CONFIGURED", "尚未完成配置");

    private final String code;
    private final String publicText;

    ApiOutcome(String code, String publicText) {
        this.code = code;
        this.publicText = publicText;
    }

    /** 写进诊断日志的固定类别名，不含正文。 */
    public String code() {
        return code;
    }

    /** 失败时允许公开的固定短句。 */
    public String publicText() {
        return publicText;
    }
}

package mcassistant.core.search;

/**
 * 一次搜索的类别。公开聊天里只出现固定短句，不带服务端原始 message。
 */
public enum SearchStatus {
    SUCCESS("成功"),
    EMPTY("没有找到相关结果"),
    NOT_CONFIGURED("尚未配置搜索 Key"),
    INVALID_QUERY("搜索词不合法"),
    TIMEOUT("搜索超时"),
    AUTH("搜索 Key 无效或已过期"),
    BALANCE("搜索账户余额不足"),
    RATE_LIMIT("搜索请求过于频繁"),
    BAD_REQUEST("搜索请求被拒绝"),
    SERVER_ERROR("搜索服务异常"),
    HTTP_ERROR("搜索服务返回异常状态"),
    NETWORK("网络连接失败"),
    REDIRECT("搜索服务返回重定向，已拒绝跟随"),
    INVALID_RESPONSE("搜索响应格式无法识别"),
    UNSAFE_CONTENT("结果包含敏感内容，已隐藏");

    private final String publicText;

    SearchStatus(String publicText) {
        this.publicText = publicText;
    }

    public String publicText() {
        return publicText;
    }

    public String code() {
        return name();
    }
}

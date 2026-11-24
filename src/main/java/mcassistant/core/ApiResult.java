package mcassistant.core;

/** 一次请求的结果：类别 + 可选回答正文（仅 SUCCESS 携带）。 */
public record ApiResult(ApiOutcome outcome, String answer) {
    public static ApiResult failure(ApiOutcome outcome) {
        return new ApiResult(outcome, null);
    }

    public static ApiResult success(String answer) {
        return new ApiResult(ApiOutcome.SUCCESS, answer);
    }
}

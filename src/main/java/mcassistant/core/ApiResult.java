package mcassistant.core;

/** 一次请求返回纯文本、已解析的等级提案或固定的失败状态。 */
public record ApiResult(ApiOutcome outcome, String answer, LevelProposal proposal, String directive, String returnedModel) {
    public ApiResult(ApiOutcome outcome, String answer, LevelProposal proposal, String directive) {
        this(outcome, answer, proposal, directive, "");
    }

    ApiResult withModel(String value) {
        return new ApiResult(outcome, answer, proposal, directive, ModelReceipts.safe(value));
    }

    public static ApiResult failure(ApiOutcome outcome) {
        return new ApiResult(outcome, null, null, null);
    }

    public static ApiResult success(String answer) {
        return new ApiResult(ApiOutcome.SUCCESS, answer, null, null);
    }

    public static ApiResult directive(String value) {
        return new ApiResult(ApiOutcome.SUCCESS, null, null, value);
    }

    static ApiResult proposed(LevelProposal proposal) {
        return new ApiResult(ApiOutcome.SUCCESS, null, proposal, null);
    }
}

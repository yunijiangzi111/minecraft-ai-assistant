package mcassistant.core;

/** 一次问答调用的入口，便于测试替换。实现必须阻塞执行，且不做应用层重试。 */
public interface ChatClient {
    ApiResult ask(String endpoint, String model, String apiKey, String question);

    default ApiResult plan(String endpoint, String model, String apiKey, String question, String guide, boolean drafting) {
        return ask(endpoint, model, apiKey, question);
    }

    default ApiResult proposeLevel(String endpoint, String model, String apiKey, String question) {
        return ApiResult.failure(ApiOutcome.TOOL_UNAVAILABLE);
    }
}

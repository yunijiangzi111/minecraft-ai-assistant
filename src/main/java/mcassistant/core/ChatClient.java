package mcassistant.core;

/** 一次问答调用的入口，便于测试替换。实现必须阻塞执行，且不做应用层重试。 */
public interface ChatClient {
    ApiResult ask(String endpoint, String model, String apiKey, String question);

    default ApiResult ask(AssistantSettings settings, String apiKey, String question) {
        return ask(settings.endpoint(), settings.model(), apiKey, question);
    }

    default ApiResult plan(AssistantSettings settings, String key, String question, String guide, boolean drafting) {
        return plan(settings.endpoint(), settings.model(), key, question, guide, drafting);
    }

    default ApiResult proposeLevel(AssistantSettings settings, String key, String question) {
        return proposeLevel(settings.endpoint(), settings.model(), key, question);
    }

    default ApiResult plan(String endpoint, String model, String apiKey, String question, String guide, boolean drafting) {
        return ask(endpoint, model, apiKey, question);
    }

    default ApiResult proposeLevel(String endpoint, String model, String apiKey, String question) {
        return ApiResult.failure(ApiOutcome.TOOL_UNAVAILABLE);
    }
}

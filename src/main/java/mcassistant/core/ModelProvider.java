package mcassistant.core;

import java.util.List;
import mcassistant.core.search.SearchApiClient;

/** 仅含公开的服务地址和推荐模型。模型 ID 始终允许玩家自行填写。 */
public enum ModelProvider {
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/chat/completions", "deepseek-flash", "deepseek-v4-pro"),
    KIMI("Kimi", "https://api.moonshot.cn/v1/chat/completions", "kimi-k2.6", "kimi-k3", "kimi-k3.1-pro"),
    QWEN("通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", "qwen3.8-flash", "qwen3.8-max", "qwen4-max"),
    MIMO("小米 MiMo", "https://api.xiaomimimo.com/v1/chat/completions", "mimo-v2.6-flash", "mimo-v2.6-pro"),
    MINIMAX_CN("MiniMax 中国", "https://api.minimax.cn/v1/chat/completions", "MiniMax-M3.1-Flash", "MiniMax-M3"),
    DOUBAO("豆包 · 火山方舟", "https://ark.cn-beijing.volces.com/api/v3/chat/completions",
            "doubao-seed-2-1-lite-260915", "doubao-seed-2-1-pro-260915"),
    GLM("智谱 GLM", "https://open.bigmodel.cn/api/paas/v4/chat/completions", "glm-4.7-flash", "glm-5.2"),
    OPENAI("OpenAI GPT", "https://api.openai.com/v1/chat/completions", "gpt-5.4-mini", "gpt-5.4-nano", "gpt-5.4"),
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            "gemini-3.5-flash-lite", "gemini-3.5-flash"),
    CLAUDE("Anthropic Claude", "https://api.anthropic.com/v1/chat/completions", "claude-haiku-4-5", "claude-sonnet-4-6"),
    MISTRAL("Mistral AI", "https://api.mistral.ai/v1/chat/completions", "mistral-small-latest", "mistral-large-latest"),
    MINIMAX_GLOBAL("MiniMax 国际", "https://api.minimax.io/v1/chat/completions", "MiniMax-M3.1-Flash", "MiniMax-M3"),
    CUSTOM("自定义", "");

    public String displayName(boolean english) {
        if (!english) return label;
        return switch (this) {
            case KIMI -> "Kimi (CN)";
            case QWEN -> "Qwen (Beijing)";
            case MIMO -> "Xiaomi MiMo";
            case MINIMAX_CN -> "MiniMax (CN)";
            case MINIMAX_GLOBAL -> "MiniMax (Global)";
            case DOUBAO -> "Doubao (Ark)";
            case GLM -> "Zhipu GLM";
            case CUSTOM -> "Custom";
            default -> label;
        };
    }

    public final String label;
    public final String endpoint;
    public final List<String> models;

    ModelProvider(String label, String endpoint, String... models) {
        this.label = label;
        this.endpoint = endpoint;
        this.models = List.of(models);
    }

    public static ModelProvider of(String endpoint) {
        if (endpoint == null || endpoint.isBlank()) return DEEPSEEK;
        for (ModelProvider provider : values()) {
            if (provider.endpoint.equals(endpoint.strip())) return provider;
        }
        return CUSTOM;
    }

    public AssistantSettings defaults() {
        return AssistantSettings.of(endpoint, models.isEmpty() ? "" : models.getFirst());
    }

    public static String endpointError(String endpoint) {
        String error = AssistantSettings.endpointError(endpoint);
        if (error != null) return error;
        if (SearchApiClient.ENDPOINT.equals(endpoint.strip())) return Messages.tr("搜索地址不能用作模型接口", "Use a chat endpoint, not a search URL.");
        return null;
    }
}

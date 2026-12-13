package mcassistant.core;

import java.util.List;
import mcassistant.core.search.SearchApiClient;

/** 仅含公开的服务地址和推荐模型。模型 ID 始终允许玩家自行填写。 */
public enum ModelProvider {
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/chat/completions", "deepseek-flash", "deepseek-v4-pro"),
    KIMI("Kimi", "https://api.moonshot.cn/v1/chat/completions", "kimi-k2.6", "kimi-k3", "kimi-k3.1-pro"),
    QWEN("通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", "qwen-flash", "qwen-plus", "qwen-max"),
    CUSTOM("自定义", "");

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
        if (SearchApiClient.ENDPOINT.equals(endpoint.strip())) return "搜索地址不能用作模型接口";
        return null;
    }
}

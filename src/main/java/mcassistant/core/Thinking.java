package mcassistant.core;

import com.google.gson.JsonObject;

import java.util.List;

/** Exact endpoint and ID only. An empty choice always leaves the provider default untouched. */
public final class Thinking {
    private Thinking() {}

    public static List<String> choices(String endpoint, String model) {
        if (model == null || endpoint == null) return List.of();
        if (ModelProvider.DEEPSEEK.endpoint.equals(endpoint)
                && (model.equals("deepseek-flash") || model.equals("deepseek-v4-pro")))
            return List.of("", "off", "low", "high", "max");
        if (!ModelProvider.QWEN.endpoint.equals(endpoint)) return List.of();
        return switch (model) {
            case "qwen4-max", "qwen4-35b-a3b" -> List.of("", "off", "low", "high", "xhigh");
            case "qwen3.8-flash", "qwen3.8-max", "qwen3.8-max-0902", "qwen3.8-27b", "qwen3.6-flash"
                    -> List.of("", "off", "low", "medium", "xhigh");
            case "qwen3.8-2.4t-a95b" -> List.of("", "low", "medium", "xhigh");
            case "qwen3.5-flash", "qwen3.5-flash-2026-02-23", "qwen3.7-flash", "qwen3.7-plus",
                    "qwen3.7-max", "qwen3.6-plus" -> List.of("", "off", "on");
            default -> List.of();
        };
    }

    public static boolean retiring(String endpoint, String model) {
        return ModelProvider.QWEN.endpoint.equals(endpoint) && model != null
                && List.of("qwen-max", "qwen-plus", "qwen-flash").contains(model);
    }

    static String valid(String endpoint, String id, String value) {
        return value != null && choices(endpoint, id).contains(value) ? value : "";
    }

    static void apply(JsonObject body, AssistantSettings settings) {
        String value = settings.effort();
        if (value.isEmpty()) return;
        if (ModelProvider.DEEPSEEK.endpoint.equals(settings.endpoint())) {
            body.addProperty("reasoning_effort", value.equals("off") ? "none" : value);
        } else if (ModelProvider.QWEN.endpoint.equals(settings.endpoint())) {
            if (!settings.model().equals("qwen3.8-2.4t-a95b")) body.addProperty("enable_thinking", !value.equals("off"));
            if (!value.equals("on") && !value.equals("off")) body.addProperty("reasoning_effort", value);
        }
    }
}

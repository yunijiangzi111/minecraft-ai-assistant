package mcassistant.core;

import java.nio.file.Path;
import java.util.function.Function;

/** Immutable request snapshot. Never switch the global model to route an individual command. */
public final class ModelRoute {
    private final AssistantSettings settings;
    private final String key;
    private final boolean deepSeekOnly;

    private ModelRoute(AssistantSettings settings, String key, boolean deepSeekOnly) {
        this.settings = settings;
        this.key = key;
        this.deepSeekOnly = deepSeekOnly;
    }

    public AssistantSettings settings() { return settings; }
    public String key() { return key; }
    public boolean deepSeekOnly() { return deepSeekOnly; }

    public static ModelRoute forCommand(String command, AssistantSettings active, AssistantSettings savedDeepSeek,
                                        Path instance, Function<String, String> credentials) {
        return bind(choose(command, active, savedDeepSeek), instance, credentials, "ds".equals(command));
    }

    public static AssistantSettings choose(String command, AssistantSettings active, AssistantSettings savedDeepSeek) {
        if ("ai".equals(command)) return active;
        if (!"ds".equals(command)) return AssistantSettings.EMPTY;
        if (ModelProvider.DEEPSEEK.endpoint.equals(active.endpoint())) return active;
        if (savedDeepSeek != null && savedDeepSeek.isConfigured()
                && ModelProvider.DEEPSEEK.endpoint.equals(savedDeepSeek.endpoint())) return savedDeepSeek;
        return AssistantSettings.EMPTY;
    }

    public static ModelRoute bind(AssistantSettings settings, Path instance, Function<String, String> credentials) {
        return bind(settings, instance, credentials, false);
    }

    private static ModelRoute bind(AssistantSettings settings, Path instance, Function<String, String> credentials,
                                   boolean deepSeekOnly) {
        if (settings == null || !settings.isConfigured()) return new ModelRoute(AssistantSettings.EMPTY, null, deepSeekOnly);
        String target = CredentialManager.targetFor(instance, settings.endpoint());
        String key = target.equals(settings.credentialTarget()) ? credentials.apply(target) : null;
        return new ModelRoute(settings, key == null || key.isBlank() ? null : key, deepSeekOnly);
    }
}

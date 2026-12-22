package mcassistant.core;

import java.util.HashMap;
import java.util.Map;

/** Client-thread, session-only record of API response metadata. No version inference or persistence. */
public final class ModelReceipts {
    private final Map<AssistantSettings, String> last = new HashMap<>();

    public void record(AssistantSettings settings, String value) {
        if (!settings.isConfigured()) return;
        if (last.size() >= 32 && !last.containsKey(settings)) last.clear();
        last.put(settings, safe(value));
    }

    public static String safe(String value, String... secrets) {
        return value != null && value.matches("[A-Za-z0-9_][A-Za-z0-9_./:@+~-]{0,127}")
                && !Redactor.hasSensitive(value, null)
                && java.util.Arrays.stream(secrets).noneMatch(key -> key != null && !key.isEmpty() && value.contains(key))
                ? value : "";
    }

    public String display(AssistantSettings settings) {
        String value = last.get(settings);
        if (value == null) return Messages.tr("暂无回执", "No response yet");
        return value.isEmpty() ? Messages.tr("未提供或已隐藏", "Missing or hidden") : value;
    }

    public void forget(String endpoint) {
        last.keySet().removeIf(settings -> settings.endpoint().equals(endpoint));
    }

    public void clear() { last.clear(); }
}

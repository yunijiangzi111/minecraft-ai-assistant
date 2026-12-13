package mcassistant.core;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/**
 * 普通配置（非秘密）：完整 HTTPS 端点、模型 ID、凭据引用。
 * 这里不得出现任何 API Key；凭据只存放在 Windows 凭据管理器中，按本实例与完整端点区分。
 */
public record AssistantSettings(String endpoint, String model, String credentialTarget) {
    public static final AssistantSettings EMPTY = new AssistantSettings("", "", "");
    public static final int MAX_ENDPOINT_CHARS = 512;
    public static final int MAX_MODEL_CHARS = 128;

    private static final Pattern CREDENTIAL_PARAMETER = Pattern.compile(
            "(?i)(?:^|[&;])(?:api[-_]?key|key|token|(?:access|auth|refresh)[-_]?token|(?:client|api)[-_]?secret"
                    + "|secret|password|passwd|authorization|(?:x[-_])?(?:api[-_])?signature|sig"
                    + "|(?:ocp[-_]apim[-_])?subscription[-_]?key)(?:=|[&;]|$)");

    public AssistantSettings {
        endpoint = endpoint == null ? "" : endpoint.strip();
        model = model == null ? "" : model.strip();
        credentialTarget = credentialTarget == null ? "" : credentialTarget.strip();
    }

    public static AssistantSettings of(String endpoint, String model) {
        return new AssistantSettings(endpoint, model, "");
    }

    public AssistantSettings withCredentialTarget(String target) {
        return new AssistantSettings(endpoint, model, target);
    }

    public boolean isConfigured() {
        return endpointError(endpoint) == null && modelError(model) == null;
    }

    /** 返回中文错误说明；合法时返回 {@code null}。 */
    public static String endpointError(String raw) {
        return endpointError(raw, null, false);
    }

    public static String endpointError(String raw, String apiKey) {
        return endpointError(raw, apiKey, false);
    }

    static String endpointError(String raw, String apiKey, boolean allowInsecureLoopback) {
        String text = raw == null ? "" : raw.strip();
        if (text.isEmpty()) {
            return "请填写完整的 HTTPS 端点";
        }
        if (text.length() > MAX_ENDPOINT_CHARS) {
            return "端点过长（上限 " + MAX_ENDPOINT_CHARS + " 字符）";
        }
        if (text.chars().anyMatch(Character::isISOControl) || text.chars().anyMatch(Character::isWhitespace)) {
            return "端点不能包含空格或控制字符";
        }
        URI uri;
        try {
            uri = new URI(text);
        } catch (URISyntaxException e) {
            return "端点不是合法的 URL";
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return "端点缺少主机名";
        }
        boolean loopback = "127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host) || "[::1]".equals(host);
        if (!"https".equalsIgnoreCase(uri.getScheme())
                && !(allowInsecureLoopback && loopback && "http".equalsIgnoreCase(uri.getScheme()))) {
            return "端点必须以 https:// 开头";
        }
        if (uri.getUserInfo() != null) {
            return "端点不能包含账号信息（user:pass@）";
        }
        if (uri.getFragment() != null) {
            return "端点不能包含 # 片段";
        }
        String query = uri.getQuery();
        if ((query != null && CREDENTIAL_PARAMETER.matcher(query).find())
                || Redactor.hasSensitive(text, apiKey)
                || Redactor.hasSensitive(uri.getSchemeSpecificPart(), apiKey)) {
            return "端点 URL 不能包含密钥或认证参数，请在 API Key 输入框填写";
        }
        return null;
    }

    /** 返回中文错误说明；合法时返回 {@code null}。 */
    public static String modelError(String raw) {
        String text = raw == null ? "" : raw.strip();
        if (text.isEmpty()) {
            return "请填写模型 ID";
        }
        if (text.length() > MAX_MODEL_CHARS) {
            return "模型 ID 过长（上限 " + MAX_MODEL_CHARS + " 字符）";
        }
        if (text.chars().anyMatch(Character::isISOControl)) {
            return "模型 ID 不能包含控制字符";
        }
        if (text.chars().anyMatch(Character::isWhitespace) || Redactor.hasSensitive(text, null)) {
            return "请填写模型 ID，不能包含空格或密钥";
        }
        return null;
    }

    /** 密钥本身只做格式检查，不落盘。 */
    public static String keyError(String raw) {
        String text = raw == null ? "" : raw.strip();
        if (text.isEmpty()) {
            return "请输入 API Key";
        }
        if (text.length() > 512) {
            return "API Key 过长";
        }
        if (text.chars().anyMatch(Character::isISOControl)) {
            return "API Key 不能包含控制字符";
        }
        return null;
    }
}

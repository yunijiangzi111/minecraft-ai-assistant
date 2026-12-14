package mcassistant.probe;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mcassistant.core.AssistantSettings;
import mcassistant.core.SettingsStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** 配置校验与配置文件落盘行为。 */
public final class SettingsGroupTests {
    private SettingsGroupTests() {
    }

    public static void run(Checks checks) {
        validation(checks);
        roundTrip(checks);
        credentialEndpoints(checks);
        corrupt(checks);
    }

    private static void validation(Checks checks) {
        checks.isTrue(AssistantSettings.endpointError("") != null, "端点为空应报错");
        checks.isTrue(AssistantSettings.endpointError("http://api.example.com/x") != null, "http 端点应报错");
        checks.isTrue(AssistantSettings.endpointError("https://api.example.com/v1/chat") == null, "https 端点应通过");
        checks.isTrue(AssistantSettings.endpointError("https://user:pass@api.example.com/x") != null, "带账号信息的端点应报错");
        checks.isTrue(AssistantSettings.endpointError("https://api.example.com/x#frag") != null, "带片段的端点应报错");
        checks.isTrue(AssistantSettings.endpointError("https://api.example.com/a b") != null, "含空格的端点应报错");
        checks.isTrue(AssistantSettings.endpointError("https://" + "a".repeat(600)) != null, "超长端点应报错");
        checks.isTrue(AssistantSettings.modelError("") != null, "空模型 ID 应报错");
        checks.isTrue(AssistantSettings.modelError("deepseek-chat") == null, "普通模型 ID 应通过");
        checks.isTrue(AssistantSettings.modelError("a".repeat(200)) != null, "超长模型 ID 应报错");
        checks.isTrue(AssistantSettings.keyError("") != null, "空 Key 应报错");
        checks.isTrue(AssistantSettings.keyError("sk-testkey123456") == null, "普通 Key 应通过");
        checks.isTrue(AssistantSettings.keyError("sk-abc\ndef") != null, "含换行的 Key 应报错");

        checks.isTrue(!AssistantSettings.EMPTY.isConfigured(), "空配置应视为未配置");
        checks.isTrue(AssistantSettings.of("https://api.example.com/v1/chat", "m").isConfigured(), "合法配置应视为已配置");
        checks.equal("t", AssistantSettings.of("https://h/p", "m").withCredentialTarget("t").credentialTarget(),
                "withCredentialTarget 应替换引用");
    }

    private static void roundTrip(Checks checks) {
        try {
            Path temp = Files.createTempDirectory("mcai-settings");
            Path file = temp.resolve("config").resolve(SettingsStore.FILE_NAME);
            SettingsStore store = new SettingsStore(file);
            AssistantSettings original = AssistantSettings
                    .of("https://api.example.com/v1/chat/completions", "deepseek-chat")
                    .withCredentialTarget("mcassistant_probe/0123456789abcdef");
            store.save(original);
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            JsonObject json = JsonParser.parseString(raw).getAsJsonObject();
            checks.equal(3, json.size(), "settings.json 只应写 3 个字段");
            checks.notContains(raw, "Authorization", "settings.json 不应包含认证头");
            checks.notContains(raw, "sk-", "settings.json 不应包含 Key 形态内容");
            checks.equal("", store.loadError(), "正常文件不应报读取错误");

            AssistantSettings loaded = store.load();
            checks.equal(original.endpoint(), loaded.endpoint(), "端点应能读回");
            checks.equal(original.model(), loaded.model(), "模型 ID 应能读回");
            checks.equal(original.credentialTarget(), loaded.credentialTarget(), "凭据引用应能读回");
            checks.isTrue(store.load().isConfigured(), "读回的配置应视为已配置");
        } catch (IOException e) {
            checks.isTrue(false, "配置读写抛异常：" + e.getClass().getSimpleName());
        }
    }

    private static void credentialEndpoints(Checks checks) {
        String base = "https://api.example.com/v1/chat/completions";
        String dummyKey = "synthetic-endpoint-credential";
        String unsafe = base + "?api_key=" + dummyKey;
        checks.isTrue(AssistantSettings.endpointError(unsafe) != null, "端点不能带认证查询参数");
        checks.isTrue(AssistantSettings.endpointError(base + "?a%70i%5Fkey=" + dummyKey) != null,
                "编码后的认证查询参数也应被拒绝");
        checks.isTrue(AssistantSettings.endpointError(base + "?api-version=2025-01-01") == null,
                "普通版本参数仍可用于端点");
        try {
            Path temp = Files.createTempDirectory("mcai-settings-credentials");
            Path file = temp.resolve(SettingsStore.FILE_NAME);
            try {
                SettingsStore store = new SettingsStore(file);
                try {
                    store.save(AssistantSettings.of(unsafe, "test-model"));
                    checks.isTrue(false, "带认证参数的端点保存时应被拒绝");
                } catch (IOException expected) {
                    checks.isTrue(Files.notExists(file), "拒绝保存后不应创建普通配置");
                    checks.isTrue(Files.notExists(file.resolveSibling(SettingsStore.FILE_NAME + ".tmp")),
                            "拒绝保存后不应创建临时配置");
                }
                for (AssistantSettings invalid : new AssistantSettings[]{
                        AssistantSettings.of(base, "sk-syntheticFixture01"),
                        AssistantSettings.of(base, "test-model").withCredentialTarget("raw-credential")}) {
                    try {
                        store.save(invalid);
                        checks.isTrue(false, "Do not write secret-shaped model IDs or arbitrary credential targets");
                    } catch (IOException expected) {
                        checks.isTrue(Files.notExists(file), "Reject unsafe fields before writing");
                    }
                }
                JsonObject legacy = new JsonObject();
                legacy.addProperty("endpoint", unsafe);
                legacy.addProperty("model", "test-model");
                legacy.addProperty("credentialTarget", "test-target");
                Files.writeString(file, legacy.toString(), StandardCharsets.UTF_8);
                AssistantSettings loaded = store.load();
                checks.isTrue(loaded.endpoint().isEmpty(), "旧配置的带凭据端点应按未配置处理");
                checks.isTrue(loaded.credentialTarget().isEmpty(), "拒用旧端点时应清除内存中的凭据引用");
                checks.contains(store.loadError(), "端点 URL", "旧配置应提示更正端点");
                checks.notContains(store.loadError(), dummyKey, "提示不应显示 URL 中的模拟密钥");
            } finally {
                Files.deleteIfExists(file);
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            checks.isTrue(false, "端点配置测试抛异常：" + e.getClass().getSimpleName());
        }
    }

    private static void corrupt(Checks checks) {
        try {
            Path temp = Files.createTempDirectory("mcai-settings-bad");
            Path file = temp.resolve(SettingsStore.FILE_NAME);
            Files.writeString(file, "{ this is not json", StandardCharsets.UTF_8);
            SettingsStore store = new SettingsStore(file);
            AssistantSettings loaded = store.load();
            checks.isTrue(loaded.endpoint().isEmpty(), "损坏文件应按未配置处理");
            checks.isTrue(!store.loadError().isEmpty(), "损坏文件应记录读取错误");

            Path missing = temp.resolve("missing.json");
            SettingsStore empty = new SettingsStore(missing);
            checks.isTrue(empty.load().endpoint().isEmpty(), "缺少文件应按未配置处理");
            checks.equal("", empty.loadError(), "缺少文件不应算读取错误");
        } catch (IOException e) {
            checks.isTrue(false, "损坏配置测试抛异常：" + e.getClass().getSimpleName());
        }
    }
}

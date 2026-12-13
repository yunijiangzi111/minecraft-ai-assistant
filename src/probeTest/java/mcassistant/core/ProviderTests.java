package mcassistant.core;

import com.google.gson.JsonParser;
import mcassistant.core.search.SearchApiClient;
import mcassistant.probe.Checks;
import java.nio.file.Path;
import java.util.HashSet;

public final class ProviderTests {
    public static void run(Checks checks) {
        var targets = new HashSet<String>();
        var game = Path.of("test-instance");
        targets.add(CredentialManager.targetFor(game, SearchApiClient.ENDPOINT));
        for (ModelProvider p : ModelProvider.values()) {
            if (p == ModelProvider.CUSTOM) continue;
            checks.equal(p, ModelProvider.of(p.endpoint), "按完整地址识别服务");
            checks.isTrue(p.defaults().isConfigured(), "默认配置可用 " + p);
            checks.isTrue(targets.add(CredentialManager.targetFor(game, p.endpoint)), "隔离搜索与各服务凭据");
            for (String id : p.models) {
                var body = JsonParser.parseString(ChatApiClient.requestBody(p.endpoint, id, "问题", "", null)).getAsJsonObject();
                checks.equal(id, body.get("model").getAsString(), "传递预设 ID");
                checks.equal(id.equals("kimi-k2.6"), body.has("thinking"), "仅 K2.6 添加非思考参数");
            }
        }
        checks.equal(ModelProvider.CUSTOM, ModelProvider.of("https://api.moonshot.cn.example.org/v1/chat/completions"), "不按域名前缀匹配");
        checks.isTrue(ModelProvider.endpointError(SearchApiClient.ENDPOINT) != null, "搜索地址不能用作模型接口");
        checks.isTrue(AssistantSettings.modelError("sk-fixture1234567890") != null, "拒绝将凭据保存成模型 ID");
        checks.notContains(ChatApiClient.requestBody("https://example.org/v1/chat/completions", "kimi-k2.6", "问题", "", null),
                "thinking", "兼容接口不添加厂商专用参数");
    }
}

package mcassistant.core;

import com.google.gson.JsonParser;
import mcassistant.core.search.SearchApiClient;
import mcassistant.probe.Checks;
import java.nio.file.Path;
import java.util.HashSet;

public final class ProviderTests {
    public static void run(Checks checks) {
        String example = "AIza" + "x".repeat(35);
        checks.isTrue(AssistantSettings.modelError(example) != null, "拒绝把 Google Key 写成模型名");
        checks.notContains(Redactor.scrub(example, null), example, "隐藏 Google Key");
        var targets = new HashSet<String>();
        var game = Path.of("test-instance");
        targets.add(CredentialManager.targetFor(game, SearchApiClient.ENDPOINT));
        for (ModelProvider p : ModelProvider.values()) {
            if (p == ModelProvider.CUSTOM) continue;
            checks.isTrue(p.endpoint.endsWith("/chat/completions"), "完整对话路径");
            checks.isTrue(p.displayName(true).chars().allMatch(ch -> ch < 128), "英文名称");
            checks.equal(p, ModelProvider.of(p.endpoint), "按完整地址识别服务");
            checks.isTrue(p.defaults().isConfigured(), "默认配置可用 " + p);
            checks.isTrue(targets.add(CredentialManager.targetFor(game, p.endpoint)), "隔离搜索与各服务凭据");
            for (String id : p.models) {
                var body = JsonParser.parseString(ChatApiClient.requestBody(p.endpoint, id, "问题", "", null)).getAsJsonObject();
                boolean miniMax = p == ModelProvider.MINIMAX_GLOBAL || p == ModelProvider.MINIMAX_CN;
                checks.equal(miniMax, body.has("reasoning_split"), "仅 MiniMax 分离思考内容");
                checks.equal(id.equals("MiniMax-M3.1-Flash"), body.has("reasoning_effort"), "限定思考参数");
                checks.equal(p == ModelProvider.CLAUDE, body.has("max_tokens"), "Claude 输出限制");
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

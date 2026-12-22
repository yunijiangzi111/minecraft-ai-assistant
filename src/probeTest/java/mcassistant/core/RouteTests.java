package mcassistant.core;

import com.google.gson.JsonParser;
import mcassistant.core.local.LocalAnswer;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.search.SearchFlow;
import mcassistant.core.search.SearchHit;
import mcassistant.core.search.SearchResult;
import mcassistant.probe.Checks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Offline tests for immutable per-command routes, ID metadata and user-selected effort. */
public final class RouteTests {
    private RouteTests() {}

    public static void run(Checks c) throws Exception {
        Path folder = Files.createTempDirectory("assistant-routes");
        String qwen = ModelProvider.QWEN.endpoint, ds = ModelProvider.DEEPSEEK.endpoint;
        String a = CredentialManager.targetFor(folder, qwen), b = CredentialManager.targetFor(folder, ds);
        var credentials = Map.of(a, "q-fixture", b, "d-fixture");
        var q = AssistantSettings.of(qwen, "qwen4-max").withEffort("xhigh").withCredentialTarget(a);
        var d = ModelProvider.DEEPSEEK.defaults().withCredentialTarget(b).withEffort("low");
        var ai = ModelRoute.forCommand("ai", q, d, folder, credentials::get);
        var deep = ModelRoute.forCommand("ds", q, d, folder, credentials::get);
        c.equal(q, ai.settings(), "AI respects the active provider");
        c.equal(d, deep.settings(), "DS uses the saved DeepSeek profile");
        c.equal("q-fixture", ai.key(), "Qwen credentials only");
        c.equal("d-fixture", deep.key(), "DeepSeek credentials only");
        c.equal(d, ModelRoute.choose("ds", d, q), "Active DeepSeek can serve both commands");
        c.equal(AssistantSettings.EMPTY, ModelRoute.choose("ds", q, null), "Missing profile does not use Qwen");
        c.equal(AssistantSettings.EMPTY, ModelRoute.choose("ds", q, q), "Wrong profile rejected");
        c.equal(AssistantSettings.EMPTY, ModelRoute.choose("unknown", q, d), "Unknown route is inert");
        c.equal(null, ModelRoute.bind(q.withCredentialTarget(b), folder, credentials::get).key(), "Forged binding rejected");
        c.equal(null, ModelRoute.bind(q, folder.resolve("other"), credentials::get).key(), "A different instance is isolated");
        c.isTrue(!ModelProvider.QWEN.models.contains("qwen-flash"), "Versioned defaults");
        for (String legacy : List.of("qwen-max", "qwen-plus", "qwen-flash")) {
            c.isTrue(Thinking.retiring(qwen, legacy), "Retirement notice");
            c.isTrue(!ModelProvider.QWEN.models.contains(legacy), "No legacy preset");
            c.isTrue(Thinking.choices(qwen, legacy).isEmpty(), "No guessed settings for aliases");
            c.equal(legacy, AssistantSettings.of(qwen, legacy).model(), "Preserve a player's existing ID");
        }
        var store = new SettingsStore(folder.resolve("settings.json"));
        store.save(q);
        c.equal(q, store.load(), "Qwen effort saved with its own profile");
        c.notContains(Files.readString(store.file()), "fixture", "Never persist keys");
        c.equal("", q.withEffort("max").effort(), "No cross-provider effort");
        c.equal("", d.withEffort("xhigh").effort(), "Unknown DS effort is omitted");
        c.equal("", AssistantSettings.of("https://custom.example/chat", "qwen4-max").withEffort("high").effort(),
                "No guessing on custom endpoints");
        c.isTrue(Thinking.choices(qwen, "qwen3.5-flash").equals(List.of("", "off", "on")), "A toggle is not a scale");
        for (var provider : List.of(ModelProvider.DEEPSEEK, ModelProvider.QWEN)) {
            for (String id : provider.models) {
                for (String level : Thinking.choices(provider.endpoint, id)) {
                    var settings = AssistantSettings.of(provider.endpoint, id).withEffort(level);
                    var body = JsonParser.parseString(ChatApiClient.requestBody(settings, "question", "", null)).getAsJsonObject();
                    c.equal(id, body.get("model").getAsString(), "Exact configured ID");
                    c.isTrue(!body.has("thinking_budget"), "No implicit budget");
                    if (level.isEmpty()) {
                        c.isTrue(!body.has("reasoning_effort") && !body.has("enable_thinking"), "Omit defaults");
                    } else if (provider == ModelProvider.DEEPSEEK) {
                        c.equal("off".equals(level) ? "none" : level, body.get("reasoning_effort").getAsString(), "DeepSeek effort");
                        c.isTrue(!body.has("enable_thinking"), "No Qwen fields");
                    } else {
                        c.equal(!level.equals("off"), body.get("enable_thinking").getAsBoolean(), "Qwen switch");
                        if (!level.equals("off")) c.equal(level, body.get("reasoning_effort").getAsString(), "Qwen effort");
                        else c.isTrue(!body.has("reasoning_effort"), "No effort in non-thinking mode");
                    }
                }
            }
        }
        String data = "{\"choices\":[{\"message\":{\"content\":\"ok\",\"model\":\"ignored\"}}]";
        for (String value : List.of("null", "true", "9", "[]", "\"bad\\nmodel\"", "\"sk-syntheticFixture123456\"",
                "\"a b\"", "\"§ltext\"", "\"\\u202Ehidden\"")) {
            var result = ChatApiClient.parseResponse(data + ",\"model\":" + value + "}", null);
            c.equal("", result.returnedModel(), "Unusable metadata is not presented");
            c.equal("ok", result.answer(), "Metadata is optional");
        }
        c.equal("", ChatApiClient.parseResponse(data + "}", null).returnedModel(), "No model means no ID inference");
        c.equal("qwen-max", ChatApiClient.parseResponse(data + ",\"model\":\"qwen-max\"}", null).returnedModel(),
                "Server alias preserved literally");
        c.equal("", ModelReceipts.safe("d-fixture", "d-fixture", "other"), "No secret echo");
        var receipts = new ModelReceipts();
        var local = new ArrayList<String>();
        var shared = new ArrayList<String>();
        var calls = new ArrayList<String>();
        var queue = new ArrayDeque<Runnable>();
        var callbacks = new ArrayDeque<Runnable>();
        var log = new Diagnostics(folder.resolve("diagnostics.log"));
        ChatClient client = (endpoint, id, key, question) -> {
            calls.add(endpoint + "|" + id + "|" + key);
            return ApiResult.success("result").withModel(endpoint.equals(ds) ? "deepseek-flash" : "qwen-alias");
        };
        var engine = new QueryEngine(local::add, shared::add, () -> q, () -> ai.key(), () -> "s-fixture",
                client, log, queue::add, callbacks::add);
        engine.setReceipts(receipts);
        engine.submit("ordinary", deep);
        c.equal(1, queue.size(), "One DS call");
        queue.remove().run();
        callbacks.remove().run();
        c.equal(List.of(ds + "|deepseek-flash|d-fixture"), calls, "DS cannot route to Qwen");
        c.equal("deepseek-flash", receipts.display(d), "Only DS receipt updated");
        c.notContains(receipts.display(q), "deepseek", "Receipt isolation");
        engine.submit("ordinary", ai);
        queue.remove().run();
        callbacks.remove().run();
        c.equal(qwen + "|qwen4-max|q-fixture", calls.getLast(), "AI cannot route to DS");
        c.equal("qwen-alias", receipts.display(q), "Returned ID may differ from the requested ID");
        engine.submit("no saved profile", ModelRoute.forCommand("ds", q, null, folder, credentials::get));
        c.contains(local.getLast(), "/ds", "An unconfigured /ds names the missing command");
        engine.submit("no key", ModelRoute.forCommand("ds", q, d, folder, ignored -> null));
        c.contains(local.getLast(), "DeepSeek", "Help identifies the missing provider");
        c.isTrue(queue.isEmpty(), "Missing DS key never consumes a fallback");
        engine.submit("do not forward q-fixture", deep);
        c.isTrue(queue.isEmpty(), "Do not leak other provider credentials");
        receipts.record(d, "ds-alias");
        receipts.forget(ds);
        c.notContains(receipts.display(d), "ds-alias", "Credential changes forget old receipts");
        c.equal("qwen-alias", receipts.display(q), "Other endpoints keep their own receipts");
        engine.submit("late query", deep);
        queue.remove().run();
        engine.reset();
        receipts.clear();
        callbacks.remove().run();
        c.notContains(receipts.display(d), "deepseek", "Drop obsolete receipts");
        c.isTrue(shared.isEmpty(), "No public output by default");
        var searches = new ArrayList<String>();
        var flow = new SearchFlow(local::add, shared::add, () -> q, ai::key, () -> "s-fixture",
                (key, text) -> { searches.add(key); return SearchResult.success(List.of(
                        new SearchHit("Test", "https://example.org/page", "Synthetic summary"))); },
                client, log, queue::add, callbacks::add);
        flow.setReceipts(receipts);
        flow.setEnabled(true);
        flow.submit("sample search", false, deep);
        queue.remove().run(); callbacks.remove().run();
        queue.remove().run(); callbacks.remove().run();
        c.equal(List.of("s-fixture"), searches, "Search uses a separate credential");
        c.equal(ds + "|deepseek-flash|d-fixture", calls.getLast(), "Search summary stays on the submitting command");
        c.equal("deepseek-flash", receipts.display(d), "Search also records the server label");
        c.isTrue(!flow.enabled(), "Search remains single-use");
        var report = LocalAnswer.of(List.of("torch ×8", "coal ×2"))
                .withView(new RecipeQuery(RecipeQuery.Kind.STOCK, "minecraft:torch", 8, 1));
        engine.setLocalProvider(question -> report);
        engine.setPublicAnswers(true);
        engine.setGuide(value -> c.equal(RecipeQuery.Kind.STOCK, value.kind(), "Resolved guide"));
        local.clear();
        engine.submitLocal("missing 8 minecraft:torch");
        c.isTrue(local.isEmpty() && shared.isEmpty() && queue.isEmpty(), "Opening a guide never echoes it");
        engine.printPrivate(report);
        c.contains(local.toString(), "coal ×2", "Opt-in local print");
        c.notContains(local.toString(), "minecraft:torch", "No raw command echo");
        c.isTrue(shared.isEmpty() && queue.isEmpty(), "Export ignores the sharing switch and never calls a model");
    }
}

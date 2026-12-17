package mcassistant.probe;

import com.sun.net.httpserver.HttpServer;
import mcassistant.core.ApiOutcome;
import mcassistant.core.ApiResult;
import mcassistant.core.AssistantSettings;
import mcassistant.core.ChatClient;
import mcassistant.core.Diagnostics;
import mcassistant.core.search.SearchApiClient;
import mcassistant.core.search.SearchFlow;
import mcassistant.core.search.SearchHit;
import mcassistant.core.search.SearchResult;
import mcassistant.core.search.SearchStatus;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** 一次搜索：HTTP 映射、请求体字段、认证头、以及「一次搜索最多一次模型总结」的流程约束。 */
public final class SearchGroupTests {
    private static final String SEARCH_KEY = "sk-searchkey1234567890";
    private static final String MODEL_KEY = "sk-modelkey1234567890";
    private static final String ENDPOINT = "https://api.example.com/v1/chat/completions";

    private SearchGroupTests() {
    }

    public static void run(Checks checks) throws Exception {
        Path dir = Files.createTempDirectory("mcai-search");
        httpChecks(checks);
        flowChecks(checks, dir);
    }

    private static SearchApiClient clientFor(HttpServer server) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        return new SearchApiClient(http, Duration.ofSeconds(5),
                "http://127.0.0.1:" + server.getAddress().getPort() + "/search");
    }

    private static HttpServer startServer(String body, int status, AtomicReference<String> seenBody,
                                          AtomicReference<String> seenAuth, AtomicInteger calls) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search", exchange -> {
            calls.incrementAndGet();
            seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            seenBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.setExecutor(null);
        server.start();
        return server;
    }

    private static void httpChecks(Checks checks) throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = startServer(
                "{\"results\":[{\"title\":\"A\",\"url\":\"https://example.com/a\",\"snippet\":\"S\"}]}",
                200, body, auth, calls);
        try {
            SearchResult result = clientFor(server).search(SEARCH_KEY, "minecraft 红石");
            checks.equal(SearchStatus.SUCCESS, result.status(), "搜索应成功");
            checks.equal(1, result.hits().size(), "应解析出 1 条结果");
            checks.equal("A", result.hits().isEmpty() ? null : result.hits().getFirst().title(), "应解析标题");
            checks.equal("Bearer " + SEARCH_KEY, auth.get(), "认证走 Authorization 头");
            String requestBody = body.get() == null ? "" : body.get();
            checks.contains(requestBody, "\"query\":\"minecraft 红石\"", "请求体应带本次关键词");
            checks.contains(requestBody, "\"count\":5", "请求体应带固定结果上限");
            checks.notContains(requestBody, "ori_question", "不应带原始问题");
            checks.notContains(requestBody, "need_content", "不应请求正文");
            checks.notContains(requestBody, "localization", "不应带定位信息");
            checks.equal(1, calls.get(), "一次搜索只发一个请求");
        } finally {
            server.stop(0);
        }

        checks.equal(SearchStatus.EMPTY, searchOnce(
                "{\"results\":[]}", 200).status(), "空结果应为 EMPTY");
        checks.equal(SearchStatus.AUTH, searchOnce(
                "{\"error\":{\"message\":\"bad key\"}}", 401).status(), "401 应为认证失败");
        checks.equal(SearchStatus.BALANCE, searchOnce(
                "{\"error\":{\"message\":\"no balance\"}}", 402).status(), "402 应为余额不足");
        checks.equal(SearchStatus.RATE_LIMIT, searchOnce(
                "{\"error\":{\"message\":\"slow down\"}}", 429).status(), "429 应为限流");
        checks.equal(SearchStatus.SERVER_ERROR, searchOnce(
                "{\"error\":{\"message\":\"boom\"}}", 500).status(), "5xx 应为服务端异常");
        checks.equal(SearchStatus.INVALID_RESPONSE, searchOnce(
                "{\"whatever\":1}", 200).status(), "结构不对应为无法识别");
        checks.equal(SearchStatus.REDIRECT, searchOnce(
                "{}", 302).status(), "3xx 应为重定向且不跟随");
    }

    private static SearchResult searchOnce(String body, int status) throws Exception {
        AtomicReference<String> seenBody = new AtomicReference<>();
        AtomicReference<String> seenAuth = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = startServer(body, status, seenBody, seenAuth, calls);
        try {
            return clientFor(server).search(SEARCH_KEY, "测试");
        } finally {
            server.stop(0);
        }
    }



    private static final class Sandbox {
        final List<String> local = new ArrayList<>();
        final List<String> publicLines = new ArrayList<>();
        final AtomicInteger searchCalls = new AtomicInteger();
        final AtomicInteger modelCalls = new AtomicInteger();
        final List<String> prompts = new ArrayList<>();
        AssistantSettings settings = AssistantSettings.of(ENDPOINT, "deepseek-chat");
        String modelKey = MODEL_KEY;
        String searchKey = SEARCH_KEY;
        SearchResult result = SearchResult.success(List.of(
                new SearchHit("Nebula 红石教程", "https://example.com/redstone", "讲红石比较器的用法")));
        ApiResult summary = ApiResult.success("红石比较器用于比较信号强度。");

        SearchFlow flow(Path log) {
            return flow(log, Runnable::run);
        }

        SearchFlow flow(Path log, Executor background) {
            Diagnostics diagnostics = new Diagnostics(log);
            return new SearchFlow(local::add, publicLines::add, () -> settings, () -> modelKey,
                    () -> searchKey,
                    (key, query) -> {
                        searchCalls.incrementAndGet();
                        return result;
                    },
                    (endpoint, model, key, prompt) -> {
                        modelCalls.incrementAndGet();
                        prompts.add(prompt);
                        return summary;
                    },
                    diagnostics, background, Runnable::run);
        }

        String publicText() {
            return String.join("\n", publicLines);
        }

        String localText() {
            return String.join("\n", local);
        }
    }

    private static void flowChecks(Checks checks, Path dir) {
        Sandbox noKey = new Sandbox();
        noKey.searchKey = null;
        SearchFlow noKeyFlow = noKey.flow(dir.resolve("nokey.log"));
        noKeyFlow.setEnabled(true);
        noKeyFlow.submit("minecraft 红石", true);
        checks.contains(noKey.localText(), "尚未配置搜索 Key", "没有搜索 Key 时应拒绝");
        checks.contains(noKey.localText(), "F8", "应提示去哪里配置");
        checks.isTrue(noKey.publicLines.isEmpty(), "凭据校验失败不应发到公共聊天");
        checks.isTrue(!noKeyFlow.enabled(), "凭据校验失败后也应关闭搜索");

        Sandbox modelOnlyKey = new Sandbox();
        modelOnlyKey.searchKey = null;
        SearchFlow modelOnlyFlow = modelOnlyKey.flow(dir.resolve("modelonly.log"));
        modelOnlyFlow.setEnabled(true);
        modelOnlyFlow.submit("minecraft 红石", true);
        checks.contains(modelOnlyKey.localText(), "尚未配置搜索 Key", "模型 Key 不能被当作搜索凭据");

        Sandbox happy = new Sandbox();
        SearchFlow happyFlow = happy.flow(dir.resolve("happy.log"));
        checks.isTrue(!happyFlow.enabled(), "搜索开关默认关闭");
        checks.isTrue(!happyFlow.submit("minecraft 红石", true), "关闭时的搜索指令应拒绝");
        happyFlow.setEnabled(true);
        checks.equal(0, happy.searchCalls.get(), "只打开开关不应发起搜索");
        checks.isTrue(happyFlow.submit("minecraft 红石", true), "开启后可以提交关键词");
        checks.isTrue(!happyFlow.enabled(), "提交后应立即关闭搜索");
        checks.equal(1, happy.searchCalls.get(), "一次授权只发一次搜索");
        checks.equal(1, happy.modelCalls.get(), "成功后最多一次模型总结");
        checks.contains(happy.publicText(), "[AI #1 搜索] minecraft 红石", "公开本次搜索关键词");
        checks.contains(happy.publicText(), "[AI #1 回复] 红石比较器", "公开模型总结");
        checks.contains(happy.publicText(), "[AI #1 来源] 1. Nebula 红石教程 — https://example.com/redstone",
                "应展示来源链接");
        checks.notContains(happy.publicText(), SEARCH_KEY, "公开聊天不应出现搜索 Key");
        checks.notContains(happy.publicText(), MODEL_KEY, "公开聊天不应出现模型 Key");
        checks.contains(happyFlow.status(), "搜索请求 1 次", "状态应统计实际启动的搜索");
        checks.contains(happyFlow.status(), "模型总结 1 次", "状态应统计实际完成的总结");

        checks.isTrue(!happyFlow.submit("minecraft 红石", true), "重复提交需重新开启");
        checks.equal(1, happy.searchCalls.get(), "重复提交不应增加搜索请求");

        Sandbox cancel = new Sandbox();
        SearchFlow cancelFlow = cancel.flow(dir.resolve("cancel.log"));
        cancelFlow.setEnabled(true);
        cancelFlow.invalidate();
        cancelFlow.submit("minecraft 红石", true);
        checks.contains(cancel.localText(), "请先打开", "取消授权后提交应被拒绝");
        checks.equal(0, cancel.searchCalls.get(), "取消授权不应发起搜索");

        Sandbox empty = new Sandbox();
        empty.result = SearchResult.success(List.of());
        SearchFlow emptyFlow = empty.flow(dir.resolve("empty.log"));
        emptyFlow.setEnabled(true);
        emptyFlow.submit("没有结果的关键词", true);
        checks.contains(empty.publicText(), "没有找到相关结果", "空结果应给简短状态");
        checks.equal(0, empty.modelCalls.get(), "空结果不应调用模型");

        Sandbox noModel = new Sandbox();
        noModel.settings = AssistantSettings.EMPTY;
        SearchFlow noModelFlow = noModel.flow(dir.resolve("nomodel.log"));
        noModelFlow.setEnabled(true);
        noModelFlow.submit("minecraft 红石", true);
        checks.contains(noModel.localText(), "没有可用的模型配置", "无模型配置时直接展示原始结果");
        checks.contains(noModel.publicText(), "[AI #1 结果] 1. Nebula 红石教程", "应展示原始结果标题");
        checks.contains(noModel.publicText(), "[AI #1 来源]", "原始结果也附来源");
        checks.equal(0, noModel.modelCalls.get(), "无模型配置不应调用模型");

        Sandbox modelFail = new Sandbox();
        modelFail.summary = ApiResult.failure(ApiOutcome.AUTH);
        SearchFlow modelFailFlow = modelFail.flow(dir.resolve("modelfail.log"));
        modelFailFlow.setEnabled(true);
        modelFailFlow.submit("minecraft 红石", true);
        checks.contains(modelFail.publicText(), "模型总结失败", "总结失败应公开简短状态");
        checks.contains(modelFail.publicText(), "[AI #1 结果]", "总结失败应展示原始结果");

        Sandbox leaky = new Sandbox();
        leaky.summary = ApiResult.success("密钥是 " + SEARCH_KEY + " 请勿外传");
        SearchFlow leakyFlow = leaky.flow(dir.resolve("leaky.log"));
        leakyFlow.setEnabled(true);
        leakyFlow.submit("minecraft 红石", true);
        checks.notContains(leaky.publicText(), SEARCH_KEY, "总结里的 Key 应被遮盖");

        Sandbox sensitive = new Sandbox();
        SearchFlow sensitiveFlow = sensitive.flow(dir.resolve("sensitive.log"));
        sensitiveFlow.setEnabled(true);
        sensitiveFlow.submit("看看 " + SEARCH_KEY, true);
        checks.contains(sensitive.localText(), "已拒绝发送", "搜索词含 Key 应拒绝");
        checks.equal(0, sensitive.searchCalls.get(), "敏感搜索词不应发起请求");
        checks.isTrue(!sensitiveFlow.enabled(), "拒绝敏感内容后应关闭搜索");
        searchPrivacyChecks(checks, dir);
        connectionResetChecks(checks, dir);
        visibilityChecks(checks, dir);
    }

    private static void searchPrivacyChecks(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox();
        sandbox.modelKey = "fixture-model-credential-long";
        sandbox.searchKey = "fixture-search-credential";
        String encodedKey = "%66" + sandbox.searchKey.substring(1);
        sandbox.result = SearchResult.success(List.of(
                new SearchHit("标题 " + sandbox.modelKey, "https://example.com/ref?token=" + sandbox.searchKey,
                        "资料 " + sandbox.searchKey),
                new SearchHit("A".repeat(76) + sandbox.searchKey, "https://example.com/" + encodedKey, "摘要"),
                new SearchHit("片段", "https://example.com/page#key=%66ixture-search-credential", "资料"),
                new SearchHit("锚点", "https://example.com/page#%66ixture-search-credential", "资料"),
                new SearchHit("公开来源", "https://example.com/safe", "公开资料")));
        sandbox.summary = ApiResult.success("测试 " + sandbox.modelKey + " " + sandbox.searchKey);
        SearchFlow flow = sandbox.flow(dir.resolve("search-privacy.log"));
        flow.setEnabled(true);
        checks.isTrue(flow.submit("示例搜索", true), "有效搜索可提交");
        String prompt = String.join("\n", sandbox.prompts);
        checks.notContains(prompt, sandbox.modelKey, "总结输入不能含模型 Key");
        checks.notContains(prompt, sandbox.searchKey, "总结输入不能含搜索 Key");
        checks.notContains(prompt, encodedKey, "总结输入不能含编码后的搜索 Key");
        checks.notContains(prompt, "AAAAfixt", "在截断标题前应先过滤 Key");
        checks.contains(prompt, "https://example.com/safe", "普通来源留在总结提示词");
        checks.notContains(sandbox.publicText(), sandbox.modelKey, "公开聊天过滤较长的模型 Key");
        checks.notContains(sandbox.publicText(), sandbox.searchKey, "公开聊天过滤较短的搜索 Key");
        checks.notContains(sandbox.publicText(), encodedKey, "公开聊天过滤编码后的搜索 Key");
        checks.contains(sandbox.publicText(), "https://example.com/safe", "普通来源照常公开");

        sandbox.publicLines.clear();
        sandbox.settings = AssistantSettings.EMPTY;
        flow.setEnabled(true);
        flow.submit("公开原始结果", true);
        checks.contains(sandbox.publicText(), "结果]", "无模型配置时公开原始结果");
        checks.notContains(sandbox.publicText(), sandbox.modelKey, "原始结果不含模型 Key");
        checks.notContains(sandbox.publicText(), sandbox.searchKey, "原始结果不含搜索 Key");

        sandbox.publicLines.clear();
        flow.setEnabled(true);
        sandbox.searchKey = "rotation-fixture-key";
        checks.isTrue(!flow.submit("rotation-fixture-key", true), "提交时检查最新凭据");
        checks.isTrue(sandbox.publicLines.isEmpty(), "换入的凭据不能公开");
    }

    private static void connectionResetChecks(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox();
        Deque<Runnable> background = new ArrayDeque<>();
        SearchFlow flow = sandbox.flow(dir.resolve("connection-reset.log"), background::add);
        flow.setEnabled(true);
        flow.submit("第一条示例搜索", true);
        background.remove().run();
        checks.contains(flow.status(), "搜索请求 1 次，模型总结 0 次", "排队中的总结尚未启动，不计数");
        flow.setEnabled(true);
        flow.reset();
        checks.isTrue(!flow.enabled(), "更换连接会关闭搜索");
        sandbox.publicLines.clear();
        background.remove().run();
        checks.contains(flow.status(), "搜索请求 0 次，模型总结 0 次", "旧连接完成不能增加新连接计数");
        checks.isTrue(sandbox.publicLines.isEmpty(), "迟到总结不能发往新连接");
    }

    private static void visibilityChecks(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox();
        Deque<Runnable> background = new ArrayDeque<>();
        SearchFlow flow = sandbox.flow(dir.resolve("visibility.log"), background::add);
        flow.setEnabled(true);
        flow.submit("本机搜索", false);
        flow.setEnabled(true);
        checks.isTrue(!flow.submit("重复提交", true), "已有请求时不能提交新的搜索");
        checks.isTrue(!flow.enabled(), "请求在途时拒绝提交也应复位");
        background.remove().run();
        background.remove().run();
        checks.equal(1, sandbox.searchCalls.get(), "在途重复提交不能增加搜索次数");
        checks.contains(sandbox.localText(), "本机搜索", "关闭公开时关键词在本机显示");
        checks.contains(sandbox.localText(), "[AI #1 来源]", "关闭公开时来源在本机显示");
        checks.isTrue(sandbox.publicLines.isEmpty(), "关闭公开时不发送公共聊天");

        flow.setEnabled(true);
        flow.submit("公开搜索", true);
        flow.stopSharing();
        background.remove().run();
        background.remove().run();
        checks.contains(sandbox.publicText(), "[AI #2 搜索] 公开搜索", "开启公开时发送搜索词");
        checks.notContains(sandbox.publicText(), "[AI #2 回复]", "关闭后剩余结果不进入公共聊天");
        checks.contains(sandbox.localText(), "[AI #2 回复]", "关闭后剩余结果改为本机显示");
    }
}

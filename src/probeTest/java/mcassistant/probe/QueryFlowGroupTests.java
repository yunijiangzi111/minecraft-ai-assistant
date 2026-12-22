package mcassistant.probe;

import mcassistant.core.ApiOutcome;
import mcassistant.core.ApiResult;
import mcassistant.core.AssistantSettings;
import mcassistant.core.ChatClient;
import mcassistant.core.Diagnostics;
import mcassistant.core.QueryEngine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Executor;

/** 公开问答流程：直提校验、发送前置检查、成功/失败/敏感/迟到/重复/长文本。 */
public final class QueryFlowGroupTests {
    private static final String ENDPOINT = "https://api.example.com/v1/chat/completions";
    private static final String MODEL = "deepseek-chat";
    private static final String KEY = "sk-flowkey1234567890";

    private QueryFlowGroupTests() {
    }

    /** 便于各个用例复用的沙盒。 */
    private static final class Sandbox {
        final List<String> local = new ArrayList<>();
        final List<String> publicLines = new ArrayList<>();
        final Deque<Runnable> queued = new ArrayDeque<>();
        final Diagnostics diagnostics;
        AssistantSettings settings = AssistantSettings.of(ENDPOINT, MODEL);
        String key = KEY;
        String searchKey;
        ChatClient client = (endpoint, model, apiKey, question) -> ApiResult.success("这是测试回答");

        Sandbox(Path diagnosticsFile) {
            diagnostics = new Diagnostics(diagnosticsFile);
        }

        QueryEngine engine(Executor background) {
            return new QueryEngine(local::add, publicLines::add, () -> settings, () -> key, () -> searchKey,
                    (endpoint, model, apiKey, question) -> client.ask(endpoint, model, apiKey, question),
                    diagnostics, background, Runnable::run);
        }

        String publicText() {
            return String.join("\n", publicLines);
        }

        String localText() {
            return String.join("\n", local);
        }
    }

    public static void run(Checks checks) throws IOException {
        Path dir = Files.createTempDirectory("mcai-query");
        inputChecks(checks, dir);
        preflightChecks(checks, dir);
        privateFlow(checks, dir);
        visibilityDuringRequest(checks, dir);
        successFlow(checks, dir);
        failureFlow(checks, dir);
        unsafeFlow(checks, dir);
        searchCredentialIsolation(checks, dir);
        duplicateAndLate(checks, dir);
        longAnswer(checks, dir);
        switchProvider(checks, dir);
    }

    private static void inputChecks(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox(dir.resolve("input.log"));
        QueryEngine engine = sandbox.engine(Runnable::run);

        engine.submit("");
        checks.contains(sandbox.localText(), "问题不能为空", "空问题应拒绝");

        sandbox.local.clear();
        engine.submit("字".repeat(181));
        checks.contains(sandbox.localText(), "最多 180", "超长问题应拒绝");

        sandbox.local.clear();
        engine.submit("带格式§符号");
        checks.contains(sandbox.localText(), "§", "含格式控制符应拒绝");

        sandbox.local.clear();
        engine.submit("第一行\n第二行");
        checks.contains(sandbox.localText(), "控制字符", "含换行应拒绝");

        sandbox.local.clear();
        engine.submit("帮我看看 " + KEY + " 这个");
        checks.contains(sandbox.localText(), "疑似密钥", "问题里出现已知 Key 应拒绝");

        checks.equal(0, sandbox.publicLines.size(), "无效输入不应发到公共聊天");
        checks.contains(engine.status(), "次数：0", "无效输入不请求模型");
        checks.isTrue(Files.notExists(dir.resolve("input.log")), "无效输入不写诊断日志");
    }

    private static void preflightChecks(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox(dir.resolve("preflight.log"));
        QueryEngine engine = sandbox.engine(Runnable::run);

        sandbox.settings = AssistantSettings.EMPTY;
        engine.setPublicAnswers(true);
        engine.submit("没问题吧");
        checks.contains(sandbox.localText(), "尚未完成配置", "未配置应提示设置");
        checks.equal(0, sandbox.publicLines.size(), "未配置不应公开发送");

        sandbox.settings = AssistantSettings.of(ENDPOINT, MODEL);
        sandbox.key = null;
        sandbox.local.clear();
        engine.setPublicAnswers(true);
        engine.submit("没问题吧");
        checks.contains(sandbox.localText(), "API Key", "缺少 Key 应提示");
        checks.equal(0, sandbox.publicLines.size(), "缺少 Key 不应公开发送");
    }

    private static void privateFlow(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox(dir.resolve("private.log"));
        List<String> supplied = new ArrayList<>();
        sandbox.client = (endpoint, model, apiKey, question) -> {
            supplied.add(question);
            return ApiResult.success("本机测试回答");
        };
        QueryEngine engine = sandbox.engine(Runnable::run);
        checks.isTrue(!engine.publicAnswers(), "新连接默认关闭问答公开");
        engine.submit("只在本机查看");
        checks.equal(List.of("只在本机查看"), supplied, "一次回车立即且仅发起一次模型调用");
        checks.contains(sandbox.localText(), "[AI #1 提问] 只在本机查看", "本机显示提问");
        checks.contains(sandbox.localText(), "[AI #1 回复] 本机测试回答", "本机显示回复");
        checks.notContains(sandbox.localText(), "[AI 诊断]", "正常回答不在聊天栏显示诊断");
        checks.isTrue(sandbox.publicLines.isEmpty(), "关闭公开时两条都不发到公共聊天");
    }

    private static void visibilityDuringRequest(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox(dir.resolve("visibility.log"));
        QueryEngine engine = sandbox.engine(sandbox.queued::add);

        engine.submit("原先是私密问答");
        engine.setPublicAnswers(true);
        sandbox.queued.remove().run();
        checks.isTrue(sandbox.publicLines.isEmpty(), "打开公开不会把已提交的私密回答发到公共聊天");

        engine.submit("这个问题已公开");
        checks.equal(List.of("[AI #2 提问] 这个问题已公开"), sandbox.publicLines, "公开开关对下一次提问生效");
        engine.setPublicAnswers(false);
        engine.setPublicAnswers(true);
        sandbox.queued.remove().run();
        checks.equal(1, sandbox.publicLines.size(), "关闭公开后，这条在途回复保持私密");
        checks.contains(sandbox.localText(), "[AI #2 回复] 这是测试回答", "撤回公开后的答复仍在本机显示");

        engine.reset();
        checks.isTrue(!engine.publicAnswers(), "换连接恢复默认的本机显示");
    }

    private static void successFlow(Checks checks, Path dir) throws IOException {
        Path log = dir.resolve("success.log");
        Sandbox sandbox = new Sandbox(log);
        QueryEngine engine = sandbox.engine(Runnable::run);

        engine.setPublicAnswers(true);
        engine.submit("今天天气怎么样");

        checks.equal(2, sandbox.publicLines.size(), "成功流程应公开发送 2 行（提问 + 回复）");
        checks.equal("[AI #1 提问] 今天天气怎么样", sandbox.publicLines.get(0), "先公开问题");
        checks.equal("[AI #1 回复] 这是测试回答", sandbox.publicLines.get(1), "再公开回答");
        checks.equal("本次连接实际启动的请求次数：1", engine.status(), "请求次数只统计实际启动的请求");

        String diagnostics = Files.readString(log, StandardCharsets.UTF_8);
        checks.contains(diagnostics, "#1 SUCCESS", "诊断应记录成功类别");
        checks.contains(diagnostics, "endpoint=", "诊断应记录端点短哈希");
        checks.notContains(diagnostics, "今天天气", "诊断不应包含问题正文");
        checks.notContains(diagnostics, KEY, "诊断不应包含 Key");
    }

    private static void failureFlow(Checks checks, Path dir) throws IOException {
        Path log = dir.resolve("failure.log");
        Sandbox sandbox = new Sandbox(log);
        sandbox.client = (endpoint, model, apiKey, question) -> ApiResult.failure(ApiOutcome.AUTH);
        QueryEngine engine = sandbox.engine(Runnable::run);

        engine.setPublicAnswers(true);
        engine.submit("验证失败路径");
        checks.equal(2, sandbox.publicLines.size(), "失败时公开问题 + 简短状态");
        checks.contains(sandbox.publicLines.get(1), "认证失败", "失败状态应是固定短句");
        checks.contains(sandbox.localText(), "AUTH", "本地诊断应给出类别");
        String diagnostics = Files.readString(log, StandardCharsets.UTF_8);
        checks.contains(diagnostics, "AUTH", "诊断日志应记录类别");
        checks.notContains(diagnostics, "验证失败路径", "诊断不应包含问题正文");
        checks.notContains(diagnostics, API_KEY_PLACEHOLDER, "诊断不应包含 Key");
    }

    private static final String API_KEY_PLACEHOLDER = KEY;

    private static void unsafeFlow(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox(dir.resolve("unsafe.log"));
        sandbox.client = (endpoint, model, apiKey, question) -> ApiResult.success("你的密钥是 " + apiKey);
        QueryEngine engine = sandbox.engine(Runnable::run);

        engine.setPublicAnswers(true);
        engine.submit("回答里会不会带 Key");
        checks.notContains(sandbox.publicText(), KEY, "公开聊天不应出现 Key");
        checks.contains(sandbox.publicText(), "回答含敏感内容，已隐藏", "含 Key 的回答应改为固定状态");
        checks.contains(sandbox.localText(), "UNSAFE_CONTENT", "本地诊断应标明敏感内容");
    }

    private static void duplicateAndLate(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox(dir.resolve("late.log"));
        QueryEngine engine = sandbox.engine(sandbox.queued::add);

        engine.setPublicAnswers(true);
        engine.submit("第一个问题");
        checks.equal(1, sandbox.publicLines.size(), "发送后先只有公开问题");
        checks.contains(engine.status(), "请求进行中", "进行中应在状态里显示");

        sandbox.local.clear();
        engine.submit("第二个问题");
        checks.contains(sandbox.localText(), "仍在进行", "同时只能有一个请求");
        checks.equal(1, sandbox.publicLines.size(), "第二个请求不应公开");

        engine.reset();
        Runnable pending = sandbox.queued.poll();
        checks.isTrue(pending != null, "后台任务应已排队");
        if (pending != null) {
            pending.run();
        }
        checks.equal(1, sandbox.publicLines.size(), "重置后迟到的结果不应公开");
    }

    private static void searchCredentialIsolation(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox(dir.resolve("search-credential.log"));
        sandbox.searchKey = "fixture-search-credential-456";
        sandbox.client = (endpoint, model, key, question) -> ApiResult.success("测试 " + sandbox.searchKey);
        QueryEngine engine = sandbox.engine(Runnable::run);

        engine.setPublicAnswers(true);
        engine.submit("测试 " + sandbox.searchKey);
        checks.notContains(sandbox.localText(), sandbox.searchKey, "普通问答校验不应回显搜索 Key");
        checks.isTrue(sandbox.publicLines.isEmpty(), "普通问答也拒绝含搜索 Key 的输入");
        checks.contains(engine.status(), "次数：0", "拒绝的搜索 Key 文本不应发送给模型");

        engine.submit("普通问题");
        checks.notContains(sandbox.publicText(), sandbox.searchKey, "普通模型回答过滤搜索 Key");
        checks.contains(sandbox.publicText(), "回答含敏感内容，已隐藏", "普通模型回答沿用敏感内容错误");
    }

    private static void switchProvider(Checks checks, Path dir) {
        Sandbox box = new Sandbox(dir.resolve("switch.log"));
        List<String> calls = new ArrayList<>();
        box.client = (endpoint, model, key, text) -> {
            calls.add(model);
            return calls.size() == 1 ? ApiResult.failure(ApiOutcome.TOOL_UNAVAILABLE) : ApiResult.success("普通回答");
        };
        QueryEngine engine = box.engine(box.queued::add);
        engine.setPublicAnswers(true);
        engine.submit("旧服务");
        engine.invalidateModel();
        box.settings = mcassistant.core.ModelProvider.QWEN.defaults();
        box.queued.remove().run();
        checks.isTrue(calls.isEmpty(), "切换后丢弃旧排队请求");
        checks.isTrue(!engine.publicAnswers(), "更换服务关闭公开");
        engine.setProposalChecks(() -> "world", value -> true);
        engine.setCommandCatalog(() -> List.of("time"), root -> "time set day");
        engine.submit("红石是什么");
        while (!box.queued.isEmpty()) box.queued.remove().run();
        checks.equal(List.of("qwen3.8-flash"), calls, "工具不可用时停止，不自动重试或切换");
        checks.contains(box.localText(), "TOOL_UNAVAILABLE", "明确标记工具不受支持");
    }

    private static void longAnswer(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox(dir.resolve("long.log"));
        String answer = "字".repeat(500);
        sandbox.client = (endpoint, model, apiKey, question) -> ApiResult.success(answer);
        QueryEngine engine = sandbox.engine(Runnable::run);

        engine.setPublicAnswers(true);
        engine.submit("长回答测试");
        int replyLines = sandbox.publicLines.size() - 1;
        checks.equal(3, replyLines, "500 字回答应分成 3 块");
        checks.isTrue(sandbox.publicLines.get(1).startsWith("[AI #1 回复] "), "第一块用回复前缀");
        checks.isTrue(sandbox.publicLines.get(2).startsWith("[AI #1] "), "后续块用简短前缀");
        for (int i = 1; i < sandbox.publicLines.size(); i++) {
            checks.isTrue(sandbox.publicLines.get(i).length() <= 200, "单行不应刷屏");
        }
    }
}

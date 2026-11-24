package mcassistant.probe;

import mcassistant.core.ApiResult;
import mcassistant.core.AssistantSettings;
import mcassistant.core.Diagnostics;
import mcassistant.core.QueryEngine;
import mcassistant.core.local.LocalAnswer;
import mcassistant.core.local.LocalAnswerProvider;
import mcassistant.core.local.LocalQuestion;
import mcassistant.core.local.PresetCatalog;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** 本地数据与本地预设：识别规则、零网络调用、路由顺序（本地数据 → 本地预设 → 模型）。 */
public final class LocalGroupTests {
    private static final String ENDPOINT = "https://api.example.com/v1/chat/completions";
    private static final String MODEL = "deepseek-chat";
    private static final String KEY = "sk-localkey1234567890";

    private LocalGroupTests() {
    }

    public static void run(Checks checks) throws Exception {
        Path dir = java.nio.file.Files.createTempDirectory("mcai-local");
        detectChecks(checks);
        presetChecks(checks);
        localFlowChecks(checks, dir);
        presetFlowChecks(checks, dir);
        localPrivacy(checks, dir);
    }

    private static void detectChecks(Checks checks) {
        checks.equal(LocalQuestion.HELD_ITEM, LocalQuestion.detect("手上是什么"), "「手上是什么」应识别为主手物品");
        checks.equal(LocalQuestion.HELD_RECIPE, LocalQuestion.detect("手上物品怎么合成"), "「手上物品怎么合成」应识别为配方查询");
        checks.equal(LocalQuestion.HELD_ITEM, LocalQuestion.detect("这是什么"), "「这是什么」应识别为主手物品");
        checks.equal(LocalQuestion.HELD_RECIPE, LocalQuestion.detect("手里这个怎么合成？"), "带标点也应识别配方");
        checks.equal(LocalQuestion.NONE, LocalQuestion.detect("今天天气怎么样"), "普通问题不应识别为本地查询");
        checks.equal(LocalQuestion.NONE, LocalQuestion.detect("手上" + "字".repeat(60)), "超长输入不应识别为本地查询");
    }

    private static void presetChecks(Checks checks) {
        PresetCatalog.PresetAction day = PresetCatalog.match("把时间改成白天");
        checks.isTrue(day != null, "「把时间改成白天」应命中白名单");
        checks.equal("time-day", day == null ? null : day.id(), "应命中白天预设");
        checks.equal("time set day", day == null ? null : day.command(), "预设命令应固定");

        PresetCatalog.PresetAction rain = PresetCatalog.match("把天气改成下雨");
        checks.isTrue(rain != null, "「把天气改成下雨」应命中白名单");
        checks.equal("weather-rain", rain == null ? null : rain.id(), "应命中下雨预设");

        checks.equal(null, PresetCatalog.match("怎么把时间改成白天"), "带「怎么」应留在问答分支");
        checks.equal(null, PresetCatalog.match("把时间改成"), "缺参数不应命中");
        checks.equal(null, PresetCatalog.match("把天气改成晴天，同时把时间改成白天"), "同时命中两条不应猜测");
        checks.equal(null, PresetCatalog.match("我昨天看到白天很好看"), "普通陈述不应命中");
    }

    private static final class Sandbox {
        final List<String> local = new ArrayList<>();
        final List<String> publicLines = new ArrayList<>();
        final List<String> executed = new ArrayList<>();
        final List<String> modelQuestions = new ArrayList<>();
        AssistantSettings settings = AssistantSettings.of(ENDPOINT, MODEL);
        String key = KEY;
        String searchKey;
        LocalAnswerProvider provider = question -> null;

        QueryEngine engine(Path log) {
            QueryEngine engine = new QueryEngine(local::add, publicLines::add, () -> settings, () -> key, () -> searchKey,
                    (endpoint, model, apiKey, question) -> {
                        modelQuestions.add(question);
                        return ApiResult.success("模型回答");
                    },
                    new Diagnostics(log), Runnable::run, Runnable::run);
            engine.setLocalProvider(provider);
            engine.setCommandRunner(executed::add);
            return engine;
        }

        String publicText() {
            return String.join("\n", publicLines);
        }

        String localText() {
            return String.join("\n", local);
        }
    }

    private static void localFlowChecks(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox();
        sandbox.provider = question -> LocalAnswer.of(List.of("主手物品：苹果（minecraft:apple）", "数量：3"));
        QueryEngine engine = sandbox.engine(dir.resolve("local.log"));

        engine.submit("手上是什么");
        checks.contains(sandbox.localText(), "[DS #1 本地] 主手物品", "回车后立即显示本地回答");
        checks.isTrue(sandbox.publicLines.isEmpty(), "关闭公开时只显示在本机");

        engine.setPublicAnswers(true);
        engine.submit("手上是什么");
        checks.equal("[DS #2 提问] 手上是什么", sandbox.publicLines.get(0), "打开公开后显示问题");
        checks.contains(sandbox.publicLines.get(1), "[DS #2 本地] 主手物品", "打开公开后显示本地答案");
        checks.equal("本次连接实际启动的请求次数：0", engine.status(), "本地回答不计请求");
        checks.isTrue(sandbox.modelQuestions.isEmpty(), "本地回答不应调用模型");

        Sandbox unavailable = new Sandbox();
        unavailable.provider = question -> LocalAnswer.unavailable("主手没有物品，先拿一件物品再问");
        QueryEngine unavailableEngine = unavailable.engine(dir.resolve("unavailable.log"));
        unavailableEngine.submit("手上是什么");
        checks.contains(unavailable.localText(), "[DS 本地] 主手没有物品", "本地不可用应提示");
        checks.isTrue(unavailable.publicLines.isEmpty(), "本地不可用不应公开");
        checks.isTrue(unavailable.modelQuestions.isEmpty(), "本地不可用不应转模型");
    }

    private static void localPrivacy(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox();
        sandbox.key = "fixture-model-secret-123";
        sandbox.searchKey = "fixture-search-secret-456";
        sandbox.provider = question -> LocalAnswer.of(List.of("自定义名称 " + sandbox.key + " " + sandbox.searchKey));
        QueryEngine engine = sandbox.engine(dir.resolve("local-privacy.log"));

        engine.submit("手上是什么");
        checks.notContains(sandbox.localText(), sandbox.key, "本地显示过滤模型 Key");
        checks.notContains(sandbox.localText(), sandbox.searchKey, "本地显示过滤搜索 Key");
        engine.setPublicAnswers(true);
        engine.submit("手上是什么");
        checks.notContains(sandbox.publicText(), sandbox.key, "公开本地回答过滤模型 Key");
        checks.notContains(sandbox.publicText(), sandbox.searchKey, "公开本地回答过滤搜索 Key");
        checks.contains(sandbox.publicText(), "已隐藏密钥", "本地回答保留脱敏标识");
    }

    private static void presetFlowChecks(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox();
        QueryEngine engine = sandbox.engine(dir.resolve("preset.log"));

        engine.submit("把时间改成白天");
        checks.contains(sandbox.localText(), "[DS 预设] /time set day", "预览应显示实际操作");
        checks.contains(sandbox.localText(), "/ds apply", "预览应说明确认方式");
        checks.isTrue(sandbox.publicLines.isEmpty(), "预设预览不应公开");
        checks.isTrue(sandbox.modelQuestions.isEmpty(), "预设预览不应联网");

        checks.isTrue(sandbox.executed.isEmpty(), "提交预设时还不能执行命令");

        engine.apply();
        checks.equal(List.of("time set day"), sandbox.executed, "apply 应只执行一次");
        checks.contains(sandbox.localText(), "已提交 /time set day", "执行后应给本地提交回执");
        checks.isTrue(sandbox.modelQuestions.isEmpty(), "预设执行不应联网");

        sandbox.local.clear();
        engine.apply();
        checks.contains(sandbox.localText(), "没有待执行的本地预设", "同一预设不能重复执行");
        checks.equal(1, sandbox.executed.size(), "重复 apply 不应再次执行");

        Sandbox localFirst = new Sandbox();
        localFirst.provider = question -> LocalAnswer.of(List.of("主手物品：时钟"));
        QueryEngine localFirstEngine = localFirst.engine(dir.resolve("order.log"));
        localFirstEngine.submit("把时间改成白天");
        checks.contains(localFirst.localText(), "本地] 主手物品：时钟", "本地数据优先于本地预设");

        Sandbox question = new Sandbox();
        QueryEngine questionEngine = question.engine(dir.resolve("question.log"));
        questionEngine.submit("怎么把时间改成白天");
        checks.equal(List.of("怎么把时间改成白天"), question.modelQuestions, "「怎么改」应立即进入问答分支");
        checks.isTrue(question.executed.isEmpty(), "问答分支不应执行命令");
    }
}

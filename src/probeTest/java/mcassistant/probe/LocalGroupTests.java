package mcassistant.probe;

import mcassistant.core.ApiResult;
import mcassistant.core.AssistantSettings;
import mcassistant.core.CommandRequest;
import mcassistant.core.EffectRequest;
import mcassistant.core.Diagnostics;
import mcassistant.core.QueryEngine;
import mcassistant.core.local.LocalAnswer;
import mcassistant.core.local.ItemCatalog;
import mcassistant.core.local.CraftPlan;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.local.RecipeQuery.Kind;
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
        recipeIndexChecks(checks);
        recipeGuideChecks(checks, dir);
        detectChecks(checks);
        presetChecks(checks);
        localFlowChecks(checks, dir);
        namedRecipeFlowChecks(checks, dir);
        modelContextChecks(checks, dir);
        presetFlowChecks(checks, dir);
        commandConfirmationChecks(checks, dir);
        effectChecks(checks);
        dynamicCommandChecks(checks, dir);
        localPrivacy(checks, dir);
    }

    private static void recipeGuideChecks(Checks checks, Path dir) {
        checks.equal(new RecipeQuery(Kind.PLAN, "火把", 65, 1), RecipeQuery.parse("材料 65 火把"), "目标产量");
        checks.equal(new RecipeQuery(Kind.PLAN, "Redstone Torch", 64, 2),
                RecipeQuery.parse(" PLAN 64   Redstone Torch #2 "), "英文名称和序号");
        checks.equal(new RecipeQuery(Kind.PLAN, "minecraft:stick", 1, 3),
                RecipeQuery.parse("摆法 minecraft:stick #3"), "查看第三种摆法");
        checks.equal(new RecipeQuery(Kind.USES, "mod:gear.large/part", 1, 2),
                RecipeQuery.parse("uses mod:gear.large/part #2"), "保留 ID");
        checks.equal(new RecipeQuery(Kind.VIEW, "Diamond Pickaxe", 1, 1), RecipeQuery.parse("view Diamond Pickaxe"),
                "默认图解数量");
        checks.equal(new RecipeQuery(Kind.VIEW, "主手", 17, 2), RecipeQuery.parse("图解 17 主手 #2"), "图解参数");
        checks.equal(new RecipeQuery(Kind.USES, "iron ingot", 1, 2, "create"),
                RecipeQuery.parse("uses iron ingot @Create #2"), "多词目标与模组过滤");
        checks.equal("/ai local 用途 minecraft:iron_ingot @* #2",
                RecipeQuery.parse("用途 minecraft:iron_ingot @* #2").command(), "模组列表翻页");
        checks.equal("/ai local 用途 minecraft:iron_ingot @create #3",
                RecipeQuery.parse("用途 minecraft:iron_ingot @create #3").command(), "翻页保留模组");
        checks.equal("", new RecipeQuery(Kind.USES, "a:b", 1, 1, "minecraft /say hi").command(), "拒绝非法筛选器");
        for (var mode : List.of(Kind.PLAN, Kind.VIEW, Kind.USES)) {
            RecipeQuery link = new RecipeQuery(mode, "mod:plate.sheet/metal", mode == Kind.USES ? 1 : 64, 3);
            for (String language : List.of("en_us", "zh_cn")) {
                mcassistant.core.Messages.setLanguage(language);
                checks.equal(link, RecipeQuery.parse(link.command().substring("/ai local ".length())), "按钮回读 " + language + mode);
            }
        }
        for (String text : List.of("用途 主手", "grid main hand", "plan 9999 held", "材料 8 手上物品", "USES Held Item")) {
            var query = RecipeQuery.parse(text);
            checks.isTrue(query.error() == null && query.held(), "主手查询 " + text);
        }
        for (String text : List.of("用途 铁锭 @", "uses iron @a:b", "图解", "view 0 torch", "材料", "用途", "plan 1", "grid", "uses #1", "plan 0 torch",
                "材料 -1 火把", "材料 10000 火把", "grid apple #0", "plan 64 torch #-1", "用途 铁锭 #",
                "plan 99999999999999999999 torch", "uses torch #999999999999", "grid stone #x")) {
            checks.isTrue(RecipeQuery.parse(text).error() != null, "拒绝无效参数 " + text);
        }
        for (String text : List.of("配方 铁锭", "iron sword recipe", "用途是什么", "planks", "run /time set day")) {
            checks.equal(null, RecipeQuery.parse(text), "不抢占既有入口 " + text);
        }
        for (String target : List.of("held", "minecraft:torch #2", "a:b\n/say hi", "a:b;c", "mod:" + "x".repeat(180))) {
            checks.equal("", new RecipeQuery(Kind.USES, target, 1, 1).command(), "不安全或过长的按钮参数");
        }
        var iron = new ItemCatalog.Entry("minecraft:iron_ingot", "铁锭");
        var block = new ItemCatalog.Entry("a:iron_block", "铁块");
        var other = new ItemCatalog.Entry("b:ingot", "铁锭");
        var catalog = new ItemCatalog(List.of(iron, block, other));
        checks.equal(List.of(other, iron), catalog.find("铁锭"), "保留同名不同 ID");
        checks.equal(List.of(iron), catalog.find("IRON INGOT"), "注册名空格与大小写");
        checks.equal(List.of(block, iron), catalog.find(" iron "), "按路径前缀过滤");
        checks.equal(List.of(), catalog.find("missing"), "空结果");
        checks.equal(List.of(block, other, iron), catalog.find(""), "稳定排序");
        checks.equal(List.of(iron), catalog.find("minecraft:iron_ingot"), "精确 ID");
        var torch = CraftPlan.calculate(65, 4, 1, List.of("coal", "stick"));
        checks.equal(17, torch.crafts(), "向上取整");
        checks.equal(68L, torch.produced(), "显示实际总产出");
        checks.equal(17, torch.materials().getFirst().required(), "火把材料总数");
        var pick = CraftPlan.calculate(2, 1, 3, java.util.Arrays.asList("d", "d", "d", null, "s", null, null, "s", null));
        checks.equal(List.of("[A][A][A]", "[-][B][-]", "[-][B][-]"), pick.rows(), "保留空格和相对位置");
        checks.equal(List.of(new CraftPlan.Material<>('A', "d", 6), new CraftPlan.Material<>('B', "s", 4)),
                pick.materials(), "按实际槽位统计重复材料");
        var mix = CraftPlan.calculate(9999, 1, 0, java.util.Collections.nCopies(9, "x"));
        checks.equal(89991, mix.materials().getFirst().required(), "九格材料上限");
        checks.isTrue(mix.rows().isEmpty(), "无序合成不伪造摆法");
        checks.equal(2147483647L, CraftPlan.calculate(5, Integer.MAX_VALUE, 1, List.of("x")).produced(), "大产量不溢出");
        for (int width : List.of(-1, 1, 2, 3, 4)) {
            try {
                CraftPlan.calculate(1, 1, width, List.of("a", "b", "c", "d", "e"));
                checks.isTrue(false, "应拒绝无效形状");
            } catch (IllegalArgumentException expected) {
                checks.isTrue(true, "拒绝无效形状");
            }
        }
        for (int requested : List.of(1, 3, 4, 5, 16, 64, 65, 9999)) {
            for (int batch : List.of(1, 2, 3, 4, 6, 8, 9, 16, 64)) {
                var plan = CraftPlan.calculate(requested, batch, 2, List.of("x", "x"));
                checks.isTrue(plan.produced() >= requested && plan.produced() - batch < requested
                        && plan.materials().getFirst().required() == plan.crafts() * 2, "最少次数 " + requested + "/" + batch);
            }
        }
        Sandbox sandbox = new Sandbox();
        var next = new RecipeQuery.Link("下一方案", new RecipeQuery(Kind.PLAN, "minecraft:stick", 12, 2));
        sandbox.provider = new LocalAnswerProvider() {
            public LocalAnswer answer(String text) {
                return LocalAnswer.of(List.of("一般配方"));
            }

            public LocalAnswer answerPrivate(String text) {
                return new LocalAnswer(List.of("材料清单"), null, List.of(next,
                        new RecipeQuery.Link("bad", new RecipeQuery(Kind.USES, "a:b /say test", 1, 2)),
                        new RecipeQuery.Link("secret", new RecipeQuery(Kind.USES, "a:" + KEY, 1, 2))));
            }
        };
        var engine = sandbox.engine(dir.resolve("guide.log"));
        List<RecipeQuery.Link> controls = new ArrayList<>();
        engine.setRecipeLinks(controls::addAll);
        engine.setPublicAnswers(true);
        engine.submitLocal("材料 12 木棍");
        checks.contains(sandbox.localText(), "材料清单", "私密查询专用入口");
        checks.isTrue(sandbox.publicLines.isEmpty() && sandbox.modelQuestions.isEmpty() && sandbox.executed.isEmpty(),
                "公开开关开启时仍不公开或执行");
        checks.equal(List.of(next), controls, "只保留有效本机按钮");
        checks.equal("/ai local 材料 12 minecraft:stick #2", next.query().command(), "下一方案保留数量和 ID");
        engine.submit("配方 木棍");
        checks.contains(sandbox.publicText(), "一般配方", "普通查询保留公开能力");
        checks.equal(1, controls.size(), "普通查询不追加私密按钮");
        sandbox.publicLines.clear();
        for (String text : List.of("能做多少 火把", "能加工多少 create:precision_mechanism", "capacity held",
                "machinecapacity sample:item #0", "我背包里能做多少个活塞？", "比方案 17 create:brass_ingot")) {
            checks.isTrue(RecipeQuery.privateShortcut(text), "private dispatch before search " + text);
            engine.submitLocal(text);
            checks.isTrue(sandbox.publicLines.isEmpty() && sandbox.modelQuestions.isEmpty() && sandbox.executed.isEmpty(),
                    "no public output, model call or action for " + text);
        }
    }

    private static void recipeIndexChecks(Checks checks) {
        var index = new RecipeIndex<String, String>(String::compareTo);
        Object connection = new Object();
        Object manager = new Object();
        int[] scans = {0};
        java.util.function.Consumer<java.util.function.BiConsumer<String, String>> scan = add -> {
            scans[0]++;
            add.accept("quartz", "z");
            add.accept("quartz", "a");
            add.accept("gear", "g" + scans[0]);
        };
        checks.equal(List.of("a", "z"), index.lookup(connection, manager, "quartz", scan), "配方排序");
        checks.equal(List.of("g1"), index.lookup(connection, manager, "gear", scan), "跨物品复用索引");
        checks.equal(List.of(), index.lookup(connection, manager, "missing", scan), "无配方");
        checks.equal(1, scans[0], "多次查询只扫描一次");
        index.clear();
        checks.equal(List.of("g2"), index.lookup(connection, manager, "gear", scan), "配方同步后刷新");
        manager = new Object();
        checks.equal(List.of("g3"), index.lookup(connection, manager, "gear", scan), "更换管理器");
        checks.equal(List.of("g4"), index.lookup(new Object(), manager, "gear", scan), "重连后刷新");
    }

    private static void detectChecks(Checks checks) {
        checks.equal(LocalQuestion.HELD_ITEM, LocalQuestion.parse("手上是什么").kind(), "「手上是什么」应识别为主手物品");
        checks.equal(LocalQuestion.HELD_RECIPE, LocalQuestion.parse("手上物品怎么合成").kind(), "「手上物品怎么合成」应识别为配方查询");
        checks.equal(LocalQuestion.HELD_ITEM, LocalQuestion.parse("这是什么").kind(), "「这是什么」应识别为主手物品");
        checks.equal(LocalQuestion.HELD_RECIPE, LocalQuestion.parse("手里这个怎么合成？").kind(), "带标点也应识别配方");
        checks.equal(LocalQuestion.NONE, LocalQuestion.parse("今天天气怎么样").kind(), "普通问题不应识别为本地查询");
        checks.equal(LocalQuestion.NONE, LocalQuestion.parse("手上" + "字".repeat(60)).kind(), "超长输入不应识别为本地查询");
        checks.equal(new LocalQuestion.Request(LocalQuestion.NAMED_RECIPE, "钻石剑"),
                LocalQuestion.parse("钻石剑怎么合成？"), "自然语言配方查询取出中文物品名");
        checks.equal(new LocalQuestion.Request(LocalQuestion.NAMED_RECIPE, "Diamond Sword"),
                LocalQuestion.parse("Diamond Sword 的配方是什么？"), "保留显示名中的空格");
        checks.equal(new LocalQuestion.Request(LocalQuestion.NAMED_RECIPE, "test_mod:parts/gear.large"),
                LocalQuestion.parse("配方 test_mod:parts/gear.large"), "保留完整 ID 的冒号、点与路径分隔符");
        checks.equal(new LocalQuestion.Request(LocalQuestion.NAMED_RECIPE, "主手部件"),
                LocalQuestion.parse("配方：主手部件"), "显式查询优先于主手提示词");
        checks.equal(new LocalQuestion.Request(LocalQuestion.NAMED_RECIPE, ""),
                LocalQuestion.parse("配方"), "显式查询缺少物品时仍是本地入口");
        checks.equal(LocalQuestion.NONE, LocalQuestion.parse("红石比较器怎么用").kind(), "用途问题继续走问答");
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

    private static void commandConfirmationChecks(Checks checks, Path dir) {
        for (String request : List.of("把我传松到要塞", "把我传送到要塞", "请帮我传送到最近的要塞", "带我去末地要塞")) {
            checks.isTrue(CommandRequest.toStronghold(CommandRequest.imperative(request)), "要塞操作：" + request);
        }
        for (String question : List.of("怎么去要塞", "要塞", "不要把我传送到要塞", "把我传送到下界要塞")) {
            checks.isTrue(!CommandRequest.toStronghold(CommandRequest.imperative(question)), "不误认：" + question);
        }
        Sandbox sandbox = new Sandbox();
        QueryEngine engine = sandbox.engine(dir.resolve("structure.log"));
        List<String> tokens = new ArrayList<>();
        Object[] world = {new Object()};
        engine.setPublicAnswers(true);
        engine.setProposalChecks(() -> world[0], cmd -> true);
        engine.setActionResolver(q -> new QueryEngine.Action("传送到最近的要塞内部", () -> sandbox.executed.add("传送")));
        engine.setConfirmationControls((token, detail) -> tokens.add(token));
        engine.submit("把我传松到要塞");
        checks.equal(1, tokens.size(), "一次请求只生成一个确认入口");
        checks.isTrue(sandbox.executed.isEmpty() && sandbox.modelQuestions.isEmpty() && sandbox.publicLines.isEmpty(),
                "确认前不执行、不调用模型、不广播操作");
        engine.clickConfirmation(tokens.getFirst(), true);
        engine.clickConfirmation(tokens.getFirst(), true);
        checks.equal(1, sandbox.executed.size(), "重复点击只执行一次");
        engine.submit("带我去要塞");
        engine.cancel();
        engine.clickConfirmation(tokens.getLast(), true);
        engine.submit("带我去要塞");
        world[0] = new Object();
        engine.clickConfirmation(tokens.getLast(), true);
        checks.equal(1, sandbox.executed.size(), "取消或切换世界后旧按钮失效");
    }

    private static void effectChecks(Checks checks) {
        var night = new EffectRequest.Effect("minecraft:night_vision", "夜视");
        var speed = new EffectRequest.Effect("minecraft:speed", "速度");
        var all = List.of(night, speed);
        checks.equal("effect clear @s", EffectRequest.resolve("清除我身上的药水效果", () -> all).command(), "截图请求清除全部自身效果");
        checks.equal("effect clear @s minecraft:night_vision", EffectRequest.resolve("只清除夜视", () -> all).command(), "按名移除时保留速度");
        checks.equal("effect clear @s minecraft:night_vision", EffectRequest.resolve("移除刚才的效果", () -> List.of(night)).command(), "按当前效果解析指代");
        checks.equal("", EffectRequest.resolve("移除刚才的效果", () -> all).command(), "多个效果时不猜测");
        checks.equal(null, EffectRequest.resolve("清除朋友的药水效果", () -> all), "其他玩家的效果不会被解释成自身效果");
    }

    private static void dynamicCommandChecks(Checks checks, Path dir) {
        var queue = new java.util.ArrayDeque<Runnable>();
        var roots = new ArrayList<>(List.of("fixture"));
        int[] invalidResponses = {0};
        String[] draft = {"fixture mode quiet"};
        var sent = new ArrayList<String>();
        var buttons = new ArrayList<String>();
        var guides = new ArrayList<String>();
        var model = new mcassistant.core.ChatClient() {
            public ApiResult ask(String e, String m, String k, String q) { throw new AssertionError(); }
            public ApiResult plan(String e, String m, String k, String q, String guide, boolean drafting) {
                guides.add(guide);
                if (drafting && invalidResponses[0] > 0) {
                    invalidResponses[0]--;
                    return ApiResult.failure(mcassistant.core.ApiOutcome.INVALID_RESPONSE);
                }
                return ApiResult.directive(drafting ? draft[0] : "fixture");
            }
        };
        var engine = new QueryEngine(s -> {}, s -> {}, () -> AssistantSettings.of(ENDPOINT, MODEL),
                () -> KEY, () -> "", model, new Diagnostics(dir.resolve("planner.log")), queue::add, Runnable::run);
        engine.setProposalChecks(() -> "world", cmd -> cmd.equals("fixture mode quiet"));
        engine.setCommandCatalog(() -> roots, root -> root + " mode quiet");
        engine.setCommandRunner(sent::add);
        engine.setConfirmationControls((token, preview) -> {
            checks.equal("/fixture mode quiet", preview, "单一按钮展示完整指令");
            buttons.add(token);
        });
        Runnable submit = () -> {
            engine.submit("让这里安静下来");
            while (!queue.isEmpty()) queue.remove().run();
        };
        submit.run();
        checks.equal(List.of("fixture", "fixture mode quiet"), guides, "只读本次连接和所选语法");
        checks.isTrue(sent.isEmpty(), "模型的工具调用不直接执行指令");
        engine.clickConfirmation(buttons.getFirst(), true);
        engine.clickConfirmation(buttons.getFirst(), true);
        checks.equal(List.of("fixture mode quiet"), sent, "点击只提交已预览命令一次");
        submit.run();
        roots.clear();
        engine.clickConfirmation(buttons.getLast(), true);
        checks.equal(1, sent.size(), "权限变化后旧按钮不能执行");
        roots.add("fixture");
        for (String invalid : List.of("unknown quiet", "fixture mode wrong", "fixture mode quiet\nother", KEY)) {
            draft[0] = invalid;
            submit.run();
        }
        checks.equal(2, buttons.size(), "无效命令、换行和敏感字段不生成按钮");
        draft[0] = "fixture mode quiet";
        engine.submit("让这里安静下来");
        queue.remove().run();
        engine.cancel();
        queue.remove().run();
        checks.equal(2, buttons.size(), "取消后不发布迟到提案");
        invalidResponses[0] = 1;
        submit.run();
        checks.equal(3, buttons.size(), "格式错误后重新拟定并校验，只生成一个新按钮");
        invalidResponses[0] = 3;
        submit.run();
        checks.equal(1, invalidResponses[0], "同一阶段最多重试一次");
        checks.equal(3, buttons.size(), "连续格式错误不发布新按钮");
    }

    private static void modelContextChecks(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox();
        QueryEngine engine = sandbox.engine(dir.resolve("context.log"));
        engine.setPublicAnswers(true);
        String question = "玫瑰石英适合用哪条路线量产？";
        String[] fact = {"create:rose_quartz 配方材料 minecraft:redstone ×8"};
        engine.setLocalProvider(new LocalAnswerProvider() {
            public LocalAnswer answer(String ignored) { return null; }
            public String modelContext(String ignored) { return fact[0]; }
        });
        engine.submit(question);
        checks.contains(sandbox.modelQuestions.getFirst(), fact[0], "普通模型问答带上相关配方");
        checks.equal("[AI #1 提问] " + question, sandbox.publicLines.getFirst(), "公开提问保留原文");
        fact[0] = KEY;
        engine.submit(question);
        checks.equal(question, sandbox.modelQuestions.getLast(), "疑似密钥不能随本地数据发给模型");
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
        checks.contains(sandbox.localText(), "[AI #1 本地] 主手物品", "回车后立即显示本地回答");
        checks.isTrue(sandbox.publicLines.isEmpty(), "关闭公开时只显示在本机");
        checks.contains(sandbox.local.getFirst(), "仅本机", "明确标记未发送的查询");
        checks.contains(sandbox.local.getLast(), "）\n数量：3", "本机保留各数据行");

        engine.setPublicAnswers(true);
        engine.submit("手上是什么");
        checks.equal("[AI #2 提问] 手上是什么", sandbox.publicLines.get(0), "打开公开后显示问题");
        checks.contains(sandbox.publicLines.get(1), "[AI #2 本地] 主手物品", "打开公开后显示本地答案");
        checks.contains(sandbox.publicLines.get(1), "）；数量：3", "公开消息保持单行");
        checks.equal(2, sandbox.publicLines.size(), "公开发送不因本机分行增加条数");
        checks.equal("本次连接实际启动的请求次数：0", engine.status(), "本地回答不计请求");
        checks.isTrue(sandbox.modelQuestions.isEmpty(), "本地回答不应调用模型");

        Sandbox unavailable = new Sandbox();
        unavailable.provider = question -> LocalAnswer.unavailable("主手没有物品，先拿一件物品再问");
        QueryEngine unavailableEngine = unavailable.engine(dir.resolve("unavailable.log"));
        unavailableEngine.submit("手上是什么");
        checks.contains(unavailable.localText(), "[AI 本地] 主手没有物品", "本地不可用应提示");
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

    private static void namedRecipeFlowChecks(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox();
        sandbox.provider = question -> {
            LocalQuestion.Request request = LocalQuestion.parse(question);
            if (request.kind() != LocalQuestion.NAMED_RECIPE) {
                return null;
            }
            if (request.target().equals("钻石剑")) {
                return LocalAnswer.of(List.of("查询物品：钻石剑", "材料：钻石 + 钻石 + 木棍"));
            }
            if (request.target().equals("玫瑰石英")) {
                return LocalAnswer.of(List.of("无序合成：材料：石英 + 红石粉 ×8"));
            }
            return LocalAnswer.unavailable("没有找到物品");
        };
        QueryEngine engine = sandbox.engine(dir.resolve("named-recipe.log"));
        for (String wording : List.of("玫瑰石英的配方有哪些", "玫瑰石英有哪些合成配方？", "请问，这个整合包里玫瑰石英怎么做？",
                "怎么制作玫瑰石英呢？", "本包里怎么做一个玫瑰石英？", "玫瑰石英的配方都有哪些？")) {
            checks.equal(new LocalQuestion.Request(LocalQuestion.NAMED_RECIPE, "玫瑰石英"),
                    LocalQuestion.parse(wording), wording);
            engine.submit(wording);
        }
        checks.contains(sandbox.localText(), "[AI #1 本地] 无序合成", "截图原问题显示查询到的本地配方");
        engine.submit("钻石剑怎么合成？");
        engine.submit("配方 fixture:missing");
        engine.submit("配方");
        checks.contains(sandbox.localText(), "材料：钻石 + 钻石 + 木棍", "指定物品配方可在本机显示");
        checks.contains(sandbox.localText(), "[AI 本地] 没有找到物品", "未找到物品时报告本地结果");
        checks.isTrue(sandbox.modelQuestions.isEmpty(), "有效、未知或缺参数的配方查询均不应转给模型");
    }

    private static void presetFlowChecks(Checks checks, Path dir) {
        Sandbox sandbox = new Sandbox();
        QueryEngine engine = sandbox.engine(dir.resolve("preset.log"));
        boolean[] allowed = {true};
        engine.setProposalChecks(() -> "world", command -> allowed[0]);
        List<String> controls = new ArrayList<>();
        engine.setConfirmationControls((token, command) -> controls.add(command));

        engine.submit("把时间改成白天");
        checks.contains(sandbox.localText(), "[AI 预设] /time set day", "预览应显示实际操作");
        checks.equal(List.of("time set day"), controls, "预览应提供该操作的按钮");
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

        engine.submit("把天气改成晴天");
        checks.equal(2, controls.size(), "Allowed weather preset has confirmation");
        allowed[0] = false;
        engine.apply();
        checks.equal(1, sandbox.executed.size(), "Lost permission between preview and confirmation");
        engine.submit("把时间改成白天");
        checks.equal(2, controls.size(), "Do not offer a button for a forbidden preset");
        allowed[0] = true;
        engine.apply();
        checks.equal(1, sandbox.executed.size(), "Restoring permission must not revive a denied preset");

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

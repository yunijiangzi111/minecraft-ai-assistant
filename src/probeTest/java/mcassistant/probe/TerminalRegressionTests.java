package mcassistant.probe;

import mcassistant.core.local.PrivateRequest;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.local.TerminalSession;

import java.util.List;

/** 独立回归：本地请求分流、配方查询解析/命令安全、终端会话记录。 */
final class TerminalRegressionTests {
    private TerminalRegressionTests() {}

    static void run(Checks c) {
        privateRequests(c);
        recipeQueries(c);
        terminalSession(c);
    }

    private static void privateRequests(Checks c) {
        String[] packPhrases = {
                "验证能否按需读取饰品栏装备的下界合金背包里的内容",
                "看看我饰品栏里装备的下界合金背包里有什么",
                "打开背饰背包",
                "check my equipped backpack contents",
                "what is inside my backpack"
        };
        for (String phrase : packPhrases) {
            c.equal(PrivateRequest.PACK, PrivateRequest.parse(phrase), "饰品背包表达本机处理: " + phrase);
        }
        c.isTrue(PrivateRequest.matches("看看我饰品栏装备的下界合金背包里有什么"), "matches 识别饰品背包查看");
        c.isTrue(!PrivateRequest.matches("我的背包能做多少火把"), "matches 不误伤容量查询");

        String[] notPack = {
                "我的背包能做多少火把",
                "能做多少 下界合金背包",
                "做 64 个 放在背包里的火把 需要什么材料",
                "备料 10 minecraft:backpack"
        };
        for (String phrase : notPack) {
            c.equal(PrivateRequest.NONE, PrivateRequest.parse(phrase), "容量/数量配方不判为饰品背包: " + phrase);
        }
    }

    private static void recipeQueries(Checks c) {
        c.equal(new RecipeQuery(RecipeQuery.Kind.USES, "主手", 1, 3, "create"),
                RecipeQuery.parse("查用途 主手 @create #3"), "用途别名支持翻页与模组过滤");
        c.equal(new RecipeQuery(RecipeQuery.Kind.COMPARE, "create:brass_ingot", 17, 2),
                RecipeQuery.parse("比方案 17 create:brass_ingot #2"), "比方案解析数量与页码");
        c.equal(new RecipeQuery(RecipeQuery.Kind.STOCK, "火把", 64, 1),
                RecipeQuery.parse("做 64 个火把缺什么材料"), "数量配方自然语句解析");
        c.equal(new RecipeQuery(RecipeQuery.Kind.STOCK, "火把", 192, 1),
                RecipeQuery.parse("每批 64 个火把，做 3 批缺什么材料"), "批量配方数量相乘");

        c.isTrue(RecipeQuery.privateShortcut("备料 10 minecraft:torch")
                        && RecipeQuery.privateShortcut("能做多少 minecraft:torch")
                        && RecipeQuery.privateShortcut("做 64 个火把需要什么材料")
                        && !RecipeQuery.privateShortcut("用途 minecraft:torch")
                        && !RecipeQuery.privateShortcut("材料 64 minecraft:torch"),
                "本地快捷判定覆盖备料/容量/自然方案且不吞用途与普通方案");

        c.equal(new RecipeQuery(RecipeQuery.Kind.CAPACITY, "火把", 1, 2),
                RecipeQuery.parse("我的背包能做多少 火把 #2"), "容量查询支持背包前缀与翻页");
        c.equal(new RecipeQuery(RecipeQuery.Kind.MACHINE_CAPACITY, "create:precision_mechanism", 1, 3),
                RecipeQuery.parse("machinecapacity create:precision_mechanism #3"), "机器容量英文命令翻页");
        c.isTrue(RecipeQuery.parse("能做多少 64 火把").error() != null
                        && RecipeQuery.parse("能做多少 64 火把").command().isEmpty(),
                "容量查询带数量被拒绝");
        c.isTrue(RecipeQuery.parse("用途 minecraft:torch #0").error() != null
                        && RecipeQuery.parse("用途 minecraft:torch #0").command().isEmpty(),
                "非法页码被拒绝且不生成命令");

        c.equal(new RecipeQuery(RecipeQuery.Kind.PLAN, "minecraft:torch", 192, 2),
                RecipeQuery.parse("plan 3x64 minecraft:torch #2"), "方案支持乘积数量与翻页");
        c.isTrue(RecipeQuery.parse("plan 3x5000 minecraft:torch #2").error() != null
                        && RecipeQuery.parse("plan 3x5000 minecraft:torch #2").command().isEmpty(),
                "超出上限的乘积数量不生成命令");
        c.equal(new RecipeQuery(RecipeQuery.Kind.PLAN, "火把", 65, 2),
                RecipeQuery.parse("材料 65 火把 #2"), "显示名可用于解析并保留页码");

        c.isTrue(new RecipeQuery(RecipeQuery.Kind.PLAN, "minecraft:torch\nmissing 1 x:y", 1, 1).command().isEmpty(),
                "含换行的目标不生成命令");
        c.isTrue(new RecipeQuery(RecipeQuery.Kind.USES, "Iron Ingot", 1, 1).command().isEmpty(),
                "非注册 ID 目标不生成命令");
        c.isTrue(RecipeQuery.parse("材料 65 火把 #2").command().isEmpty(),
                "中文显示名不直接拼命令");
        c.isTrue(RecipeQuery.parse("用途 minecraft:torch @../bad #1").error() != null
                        && RecipeQuery.parse("用途 minecraft:torch @../bad #1").command().isEmpty(),
                "非法模组命名空间被拒绝");
        c.isTrue(new RecipeQuery(RecipeQuery.Kind.SUPPLY, "minecraft:torch", 9999, 1).error() == null
                        && !new RecipeQuery(RecipeQuery.Kind.SUPPLY, "minecraft:torch", 9999, 1).command().isEmpty()
                        && new RecipeQuery(RecipeQuery.Kind.SUPPLY, "minecraft:torch", 10000, 1).error() != null
                        && new RecipeQuery(RecipeQuery.Kind.SUPPLY, "minecraft:torch", 10000, 1).command().isEmpty(),
                "数量边界 9999 合法而 10000 被拒绝");

        c.isTrue(roundTrips(
                        new RecipeQuery(RecipeQuery.Kind.PLAN, "minecraft:torch", 64, 1),
                        new RecipeQuery(RecipeQuery.Kind.VIEW, "minecraft:diamond_pickaxe", 2, 2),
                        new RecipeQuery(RecipeQuery.Kind.STOCK, "minecraft:torch", 65, 3),
                        new RecipeQuery(RecipeQuery.Kind.PROCESS, "create:brass_ingot", 17, 2),
                        new RecipeQuery(RecipeQuery.Kind.SUPPLY, "create:precision_mechanism", 10, 2),
                        new RecipeQuery(RecipeQuery.Kind.COMPARE, "create:brass_ingot", 17, 2)),
                "合法 ID 的方案类命令可往返解析");
        c.isTrue(roundTrips(
                        new RecipeQuery(RecipeQuery.Kind.CAPACITY, "minecraft:torch", 1, 2),
                        new RecipeQuery(RecipeQuery.Kind.MACHINE_CAPACITY, "create:precision_mechanism", 1, 3)),
                "合法 ID 的容量类命令可往返解析");
        c.isTrue(roundTrips(
                        new RecipeQuery(RecipeQuery.Kind.USES, "minecraft:torch", 1, 2, "create"),
                        new RecipeQuery(RecipeQuery.Kind.JEI, "minecraft:torch", 1, 1),
                        new RecipeQuery(RecipeQuery.Kind.JEI_USES, "minecraft:torch", 1, 1)),
                "合法 ID 的用途/JEI 命令可往返解析");
    }

    private static boolean roundTrips(RecipeQuery... queries) {
        for (RecipeQuery query : queries) {
            String command = query.command();
            if (command.isEmpty() || !command.startsWith("/ai local ")
                    || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) {
                return false;
            }
            RecipeQuery parsed = RecipeQuery.parse(command.substring("/ai local ".length()));
            if (!query.equals(parsed)) return false;
        }
        return true;
    }

    private static void terminalSession(Checks c) {
        TerminalSession plans = new TerminalSession();
        RecipeQuery supply = RecipeQuery.parse("备料 10 create:precision_mechanism #2");
        plans.remember(supply, 99);
        plans.remember(supply, 90);
        plans.remember(supply, 80);
        c.equal(List.of(new TerminalSession.Plan(supply, 90), new TerminalSession.Plan(supply, 99)),
                plans.plans(), "方案置信度仅接受90/95/99并按新到旧保存");

        plans.clearPlans();
        RecipeQuery plan = RecipeQuery.parse("材料 64 minecraft:torch #2");
        plans.remember(plan, 99);
        plans.remember(RecipeQuery.parse("用途 minecraft:torch #2"), 95);
        plans.remember(new RecipeQuery(RecipeQuery.Kind.SUPPLY, "not an id", 10, 1), 95);
        c.equal(List.of(new TerminalSession.Plan(plan, 95)), plans.plans(),
                "方案置信度固定95且拒绝用途与非法ID");

        plans.clearPlans();
        plans.remember(supply, 95);
        plans.remember(supply, 95);
        c.equal(List.of(new TerminalSession.Plan(supply, 95)), plans.plans(), "重复方案去重");

        plans.clearPlans();
        for (int i = 1; i <= 25; i++) {
            plans.remember(new RecipeQuery(RecipeQuery.Kind.SUPPLY, "minecraft:item" + i, 1, 1), 95);
        }
        List<TerminalSession.Plan> cappedPlans = plans.plans();
        c.isTrue(cappedPlans.size() == 24
                        && cappedPlans.get(0).query().target().equals("minecraft:item25")
                        && cappedPlans.get(23).query().target().equals("minecraft:item2")
                        && cappedPlans.stream().noneMatch(p -> p.query().target().equals("minecraft:item1")),
                "方案容量24并淘汰最旧");

        TerminalSession history = new TerminalSession();
        history.record("铁锭怎么合成", "用铁矿石烧制");
        history.record("推荐一个建筑搭配方案", "试试石砖");
        c.equal(List.of(
                        new TerminalSession.Exchange("推荐一个建筑搭配方案", "试试石砖", true),
                        new TerminalSession.Exchange("铁锭怎么合成", "用铁矿石烧制", false)),
                history.history(), "问答倒序保存并标记推荐方案");

        history.record("   ", "回答");
        history.record("问题", "  ");
        history.record(null, "回答");
        c.equal(2, history.history().size(), "空白问答不记录");

        history.record("铁锭怎么合成", "用铁矿石烧制");
        c.equal(List.of(
                        new TerminalSession.Exchange("铁锭怎么合成", "用铁矿石烧制", false),
                        new TerminalSession.Exchange("推荐一个建筑搭配方案", "试试石砖", true)),
                history.history(), "重复问答去重并移到最新");

        TerminalSession many = new TerminalSession();
        for (int i = 1; i <= 33; i++) {
            many.record("问题" + i, "回答" + i);
        }
        List<TerminalSession.Exchange> cappedHistory = many.history();
        c.isTrue(cappedHistory.size() == 32
                        && cappedHistory.get(0).question().equals("问题33")
                        && cappedHistory.get(31).question().equals("问题2")
                        && cappedHistory.stream().noneMatch(e -> e.question().equals("问题1")),
                "问答容量32并淘汰最旧");

        TerminalSession truncated = new TerminalSession();
        truncated.record("a".repeat(200), "😀".repeat(2001));
        TerminalSession.Exchange cut = truncated.history().get(0);
        c.equal("a".repeat(180) + "…", cut.question(), "问题按码点截断到180");
        c.equal("😀".repeat(2000) + "…", cut.answer(), "回答按码点截断到2000且不拆代理对");

        TerminalSession secrets = new TerminalSession();
        secrets.record("请使用 sk-" + "a".repeat(32) + " 查询", "普通回答");
        c.equal(0, secrets.history().size(), "凭据形态问题不入库");
        secrets.record("普通问题", "Authorization: Bearer " + "example".repeat(5));
        c.equal(0, secrets.history().size(), "凭据形态回答不入库");

        TerminalSession clearing = new TerminalSession();
        clearing.remember(new RecipeQuery(RecipeQuery.Kind.SUPPLY, "minecraft:torch", 5, 1), 95);
        clearing.record("普通问题", "普通回答");
        clearing.mark(new TerminalSession.Point("minecraft:overworld", 1, 64, 1));
        clearing.clearHistory();
        c.isTrue(clearing.history().isEmpty() && clearing.plans().size() == 1 && clearing.points().size() == 1,
                "仅清理历史时保留方案和坐标");
        clearing.clear();
        c.isTrue(clearing.plans().isEmpty() && clearing.history().isEmpty() && clearing.points().isEmpty(),
                "clear清理全部记录");

        TerminalSession one = new TerminalSession();
        TerminalSession two = new TerminalSession();
        one.remember(new RecipeQuery(RecipeQuery.Kind.SUPPLY, "minecraft:torch", 5, 1), 95);
        one.record("甲的问题", "甲的答案");
        one.mark(new TerminalSession.Point("minecraft:nether", 0, 0, 0));
        c.isTrue(two.plans().isEmpty() && two.history().isEmpty() && two.points().isEmpty(),
                "不同会话记录互相隔离");
        one.clear();
        two.record("乙的问题", "乙的答案");
        c.equal(1, two.history().size(), "清理一个会话不影响另一个会话");
    }
}

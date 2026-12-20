package mcassistant.probe;

import mcassistant.core.Messages;
import mcassistant.core.local.PlanComparison;
import mcassistant.core.local.PlanComparison.Cost;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.local.RecipeQuery.Kind;
import mcassistant.core.local.StockPlan;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.IntFunction;

final class ComparisonTests {
    private static final String ID = "sample:alloy";

    static void run(Checks c) {
        Messages.setLanguage("zh_cn");
        quantities(c);
        var summary = Cost.summarize("工作台", new StockPlan(7, List.of(7, 10)), 17, false, false,
                i -> i == 0 ? "煤炭" : "木棍");
        c.equal(17L, summary.missing(), "shortage count includes every ingredient");
        c.equal("木棍 ×10 等", summary.shortage(), "preview largest missing ingredient");
        var huge = Cost.summarize("工作台", new StockPlan(0, List.of(Integer.MAX_VALUE, Integer.MAX_VALUE)), 1,
                false, false, i -> "木".repeat(100));
        c.equal(4294967294L, huge.missing(), "comparison item count uses long");
        c.contains(huge.shortage(), "…", "bound long labels");
        c.equal("", Cost.summarize("工作台", new StockPlan(7, List.of(0, 0)), 7, false, false,
                i -> { throw new AssertionError(); }).shortage(), "ready plan needs no preview");
        for (String text : List.of("比方案", "比方案 #2", "比方案17 sample:alloy", "比方案　17　主手",
                "compareplans 0 held", "compareplans 5 held #oops")) {
            c.isTrue(RecipeQuery.privateShortcut(text), "comparison stays local " + text);
        }
        var q = new RecipeQuery(Kind.COMPARE, ID, 17, 1);
        c.equal(q, RecipeQuery.parse("比方案17 sample:alloy"), "comparison without initial space");
        c.equal(q, RecipeQuery.parse("COMPAREPLANS 17 sample:alloy"), "comparison in English");
        c.equal("/ai local 比方案 17 sample:alloy #1", q.command(), "safe comparison command");
        c.isTrue(RecipeQuery.parse("比方案 0 test").error() != null, "zero target rejected");
        c.isTrue(RecipeQuery.parse("比方案 10000 held").error() != null, "over limit");
        c.isTrue(RecipeQuery.parse("比方案 23").error() != null, "missing item");
        c.equal("", RecipeQuery.parse("比方案 5 a:b /say x").command(), "unsafe link");
        c.isTrue(!RecipeQuery.privateShortcut("compareplansx 1"), "separate verb");
        var example = PlanComparison.page(q, ID, "合金", 2, 2,
                i -> {
                    if (i == 2) throw new IllegalArgumentException("special ingredient");
                    return new Cost("工作台", 3, 17, 14, false, false);
                }, i -> new Cost("搅拌器", 9, 9, 0, i == 1, i == 2));
        c.contains(example.lines().get(2), "搅拌器 #2", "ready without unchecked extras first");
        c.contains(example.lines().get(2), "95%", "probability estimate");
        c.contains(example.lines().get(3), "另核流体", "additional inputs");
        c.contains(example.lines().get(4), "缺 14", "remaining item count");
        c.contains(example.lines().get(5), "无法核对", "avoid reporting unreadable plan as zero cost");
        c.equal(new RecipeQuery(Kind.SUPPLY, ID, 17, 2), example.links().getFirst().query(),
                "sorting preserves machine index");
        c.equal(new RecipeQuery(Kind.STOCK, ID, 17, 1), example.links().get(2).query(),
                "sorting preserves crafting index");
        c.equal(q, example.links().getLast().query(), "refresh comparison");
        c.isTrue(!PlanComparison.page(q, ID, "none", 0, 0, i -> null, i -> null).isAvailable(), "no plans");
        Messages.setLanguage("en_us");
        for (int crafts : List.of(0, 1, 2, 3, 7, 12)) {
            for (int machines : List.of(0, 1, 2, 4, 9, 15)) {
                if (crafts + machines == 0) continue;
                var seen = new HashSet<RecipeQuery>();
                List<String> evaluated = new ArrayList<>();
                IntFunction<Cost> craft = n -> {
                    evaluated.add("c" + n);
                    return new Cost("Crafting", 0, 1, 5, false, false);
                };
                IntFunction<Cost> machine = n -> {
                    evaluated.add("m" + n);
                    return n % 2 == 0 ? null : new Cost("Mixer", 0, 1, 2, true, false);
                };
                int pages = Math.ceilDiv(crafts + machines, 4);
                for (int p = 1; p <= pages + 1; p++) {
                    var current = new RecipeQuery(Kind.COMPARE, ID, 17, p);
                    evaluated.clear();
                    var result = PlanComparison.page(current, ID, "Alloy", crafts, machines, craft, machine);
                    if (p > pages) {
                        c.isTrue(!result.isAvailable() && evaluated.isEmpty(), "no evaluation beyond last page");
                        continue;
                    }
                    c.equal(Math.min(4, crafts + machines - 4 * (p - 1)), evaluated.size(), "bounded page work");
                    c.isTrue(result.lines().size() <= 7, "fits private chat");
                    if (p == 1 && crafts > 0 && machines > 0)
                        c.isTrue(evaluated.containsAll(List.of("c1", "m1")), "show both sources on first page");
                    for (var link : result.links()) {
                        var next = link.query();
                        c.equal(next, RecipeQuery.parse(next.command().substring(10)), "safe English link");
                        if (next.kind() == Kind.COMPARE) {
                            c.isTrue(next.page() >= 1 && next.page() <= pages && Math.abs(p - next.page()) <= 1,
                                    "navigation stays in bounds");
                        } else {
                            boolean machinePlan = next.kind() == Kind.SUPPLY;
                            c.equal(current, PlanComparison.forPlan(ID, 17, next.page(), machinePlan,
                                    machinePlan ? crafts : machines).query(), "detail returns to containing page");
                            c.isTrue(next.amount() == 17 && next.target().equals(ID) && next.page() >= 1
                                    && next.page() <= (next.kind() == Kind.STOCK ? crafts : machines)
                                    && seen.add(next), "one detail link per original plan");
                        }
                    }
                }
                c.equal(crafts + machines, seen.size(), "nothing skipped by interleaving");
            }
        }
        Messages.setLanguage("zh_cn");
    }

    private static void quantities(Checks c) {
        c.equal(192, RecipeQuery.parse("材料 3x64 火把").amount(), "plan multiplies lowercase x");
        c.equal("火把", RecipeQuery.parse("材料 3x64 火把").target(), "multiplication keeps the item name");
        c.equal(32, RecipeQuery.parse("缺料 2X16 torch").amount(), "missing multiplies uppercase X");
        c.equal(256, RecipeQuery.parse("工序 4×64 create:brass_ingot").amount(), "process multiplies unicode times sign");
        c.equal(256, RecipeQuery.parse("备料 4*64 create:precision_mechanism").amount(), "supplies multiplies asterisk");
        c.equal(9999, RecipeQuery.parse("比方案 1x9999 create:brass_ingot").amount(), "product at MAX_AMOUNT is allowed");
        c.isTrue(RecipeQuery.parse("材料 9999x1 火把").error() == null, "reversed boundary factors are allowed");
        c.isTrue(RecipeQuery.parse("材料 100x100 火把").error() != null, "product above MAX_AMOUNT reports an error");
        c.isTrue(RecipeQuery.parse("缺料 9999x2 torch").error() != null, "overflow of the product reports an error");
        c.isTrue(RecipeQuery.parse("材料 0x64 火把").error() != null, "zero factor reports an error");
        c.isTrue(RecipeQuery.parse("材料 64x0 火把").error() != null, "trailing zero factor reports an error");
        c.isTrue(RecipeQuery.parse("材料 10000x1 火把").error() != null, "factor above MAX_AMOUNT reports an error");
        c.isTrue(RecipeQuery.parse("材料 1x10000 火把").error() != null, "second factor above MAX_AMOUNT reports an error");
        c.isTrue(RecipeQuery.parse("材料 1000000000x1000000000 火把").error() != null, "huge factors do not overflow into a valid amount");
        c.equal("x 64 火把", RecipeQuery.parse("材料 3 x 64 火把").target(), "spaces around the operator are not multiplication");
        c.isTrue(RecipeQuery.parse("材料 3xx64 火把").error() != null, "doubled operator is not multiplication");
        c.equal(64, RecipeQuery.parse("材料 64 火把").amount(), "single quantity still works");
        c.equal(64, RecipeQuery.parse("plan 64 minecraft:torch").amount(), "namespaced single quantity still works");
        c.equal("iron ingot", RecipeQuery.parse("plan 64 iron ingot").target(), "multi-word English item still works");
        c.equal(2, RecipeQuery.parse("材料 64 火把 #2").page(), "page suffix still works with plain quantity");
        c.equal(3, RecipeQuery.parse("材料 2x32 火把 #3").page(), "page suffix still works with multiplication");
        c.equal(1, RecipeQuery.parse("摆法 钻石镐").amount(), "default amount stays 1");
        c.isTrue(RecipeQuery.parse("材料").error() != null, "bare plan command still reports an error");
        c.isTrue(RecipeQuery.parse("能做多少 3x64 火把").error() != null, "capacity still rejects quantities");
        c.isTrue(RecipeQuery.parse("缺料 2x64").error() != null, "missing item after product");
        c.equal(new RecipeQuery(Kind.VIEW, "iron ingot", 48, 2),
                RecipeQuery.parse("view 3x16 iron ingot #2"), "view with a multi-word target and page");
        c.isTrue(RecipeQuery.privateShortcut("缺料 3×64 火把"), "multiplied quantities stay local");
    }
}

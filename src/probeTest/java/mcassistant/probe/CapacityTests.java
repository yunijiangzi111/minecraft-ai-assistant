package mcassistant.probe;

import com.google.gson.JsonParser;
import mcassistant.core.Messages;
import mcassistant.core.local.BatchChance;
import mcassistant.core.local.CapacityReport;
import mcassistant.core.local.CraftPlan;
import mcassistant.core.local.CreateProcess;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.local.StockPlan;

import java.util.List;
import java.util.function.Function;

final class CapacityTests {
    private record Stack(String type, int count) {}

    private static CreateProcess.Run run(String json) {
        return CreateProcess.oneRun(JsonParser.parseString(json).getAsJsonObject(), "sample:alloy", Function.identity());
    }

    private static StockPlan check(CraftPlan<String> unit, Stack... stacks) {
        return StockPlan.capacity(unit, List.of(stacks), Stack::count, (tag, stack) -> tag.contains(stack.type()));
    }

    static void run(Checks c) {
        Messages.setLanguage("zh_cn");
        specialInputs(c);
        var torch = CraftPlan.calculate(1, 4, 1, List.of("CF", "S"));
        var stock = check(torch, new Stack("C", 6), new Stack("F", 4), new Stack("S", 7), new Stack("X", 64));
        c.equal(new StockPlan(7, List.of(0, 1)), stock, "fuel variants and limiting sticks");
        var report = CapacityReport.create("工作台", CreateProcess.Yield.fixed(4), torch, stock,
                key -> key.equals("S") ? "木棍" : "煤炭", n -> List.of());
        var lines = report.lines();
        c.equal("/ai local 缺料 32 minecraft:torch #2", report.nextLink("minecraft:torch", 2, false).query().command(),
                "next whole craft retains plan");
        c.isTrue(new CapacityReport(List.of(), 9999, 10000).nextLink("a:b", 1, true) == null, "skip oversized target");
        c.contains(lines.get(1), "共可做 28", "report actual output, not run count");
        c.contains(lines.getLast(), "再做一次还缺  木棍 ×1", "bottleneck after all crafts");
        c.equal(new StockPlan(0, List.of(1, 1)), check(torch), "first run without stock");
        var large = CraftPlan.calculate(1, 64, 1, List.of("A"));
        c.equal(2304, check(large, java.util.Collections.nCopies(36, new Stack("A", 64)).toArray(Stack[]::new))
                .readyCrafts(), "full inventory independent of requested item limit");
        c.equal(147456L, CreateProcess.Yield.fixed(64).supported(2304, 95), "fixed outputs are not clipped");
        c.equal(new StockPlan(3, List.of(2)), check(CraftPlan.calculate(1, 1, 0, List.of("A", "A", "A")),
                new Stack("A", 10)), "carry remainder to next batch");
        var assembly = run(ProcessTests.SEQUENCE);
        c.equal(new CreateProcess.Yield(1, 1, .8), assembly.output(), "weighted assembly");
        c.equal(List.of(new CreateProcess.Demand(List.of("#c:plates/base"), 1),
                new CreateProcess.Demand(List.of("sample:part"), 5)), assembly.materials(), "one complete assembly");
        c.equal(List.of("另备流体  ~sample:oil 16000 mB"), assembly.separate().apply(16), "scale fluids for actual runs");
        c.equal(10L, assembly.output().supported(16, 95), "sixteen attempts support ten");
        var estimate = CapacityReport.create(assembly.machine(), assembly.output(), torch,
                new StockPlan(16, List.of(1, 1)), Function.identity(), assembly.separate());
        c.equal("/ai local 备料 11 sample:alloy #3", estimate.nextLink("sample:alloy", 3, true).query().command(),
                "plan for one more supported success at 95 percent");
        c.equal(9L, assembly.output().supported(15, 95), "fifteen attempts do not support ten");
        c.equal(20L, run(ProcessTests.SEQUENCE.replace("\"chance\":120", "\"chance\":120,\"count\":2"))
                .output().supported(16, 95), "whole result stack, each draw worth two");
        var independent = run(ProcessTests.MIX.replace("\"count\":2", "\"count\":2,\"chance\":0.125"));
        c.equal(new CreateProcess.Yield(2, 1, 0.125), independent.output(), "two independent rolls per run");
        c.equal(4L, independent.output().supported(30, 95), "inverse processing yield");
        c.equal(0L, run(ProcessTests.MIX.replace("\"count\":2", "\"chance\":0.0000001"))
                .output().supported(100, 90), "rare but readable per run");
        var kept = run(ProcessTests.MIX.replace("\"heat_requirement\":\"heated\"", "\"keep_held_item\":true"));
        c.equal(List.of("保留工具  sample:b ×1"), kept.separate().apply(12), "never multiply reusable tool");
        c.equal(1, kept.materials().size(), "tool does not limit material count");
        c.equal(9999, BatchChance.supported(12591, 1, .8, 95), "large binomial search");
        c.equal(9998, BatchChance.supported(12590, 1, .8, 95), "large binomial boundary");
        c.equal(9999, BatchChance.supported(1, Integer.MAX_VALUE, .5, 95), "large output work cap");
        for (Runnable invalid : List.<Runnable>of(
                () -> BatchChance.supported(-1, 2, .5, 95),
                () -> BatchChance.supported(1, 0, .5, 95),
                () -> BatchChance.supported(1, 2, Double.NaN, 95),
                () -> BatchChance.supported(1, 2, .5, 100),
                () -> check(new CraftPlan<>(1, 0, List.of(), List.of())),
                () -> check(CraftPlan.calculate(3, 1, 1, List.of("A"))),
                () -> run(ProcessTests.MIX.replace("tag\"", "components\"")))) {
            boolean rejected = false;
            try { invalid.run(); } catch (IllegalArgumentException e) { rejected = true; }
            c.isTrue(rejected, "invalid inventory, recipe or probability");
        }
        c.equal("火把", RecipeQuery.parse("我背包里能做多少个火把？").target(), "natural capacity");
        c.equal("活塞", RecipeQuery.parse("能做多少活塞").target(), "no space required");
        c.isTrue(RecipeQuery.parse("能加工多少 主手").held(), "main hand query");
        for (String text : List.of("能做多少", "能做多少？", "capacity 3 torch", "machinecapacity",
                "能加工多少 #2", "能加工多少 a:b #0", "CAPACITY held #oops")) {
            c.isTrue(RecipeQuery.privateShortcut(text), "stay private " + text);
            c.isTrue(RecipeQuery.parse(text).error() != null, "reject missing item, amount or invalid page " + text);
        }
        for (String text : List.of("capacitybuilding", "什么是capacity", "能做什么", "machinecapacityx"))
            c.isTrue(!RecipeQuery.privateShortcut(text), "unrelated question " + text);
        for (String language : List.of("zh_cn", "en_us")) {
            Messages.setLanguage(language);
            for (String verb : List.of("能做多少", "能加工多少", "CAPACITY", "MachineCapacity")) {
                var q = RecipeQuery.parse(verb + " create:shaft #2");
                c.equal(2, q.page(), "capacity page");
                c.isTrue(q.command().startsWith("/ai local "), "local link");
                c.equal(q, RecipeQuery.parse(q.command().substring(10)), "language-independent link " + verb);
                c.equal("", RecipeQuery.parse(verb + " a:b /say x").command(), "never run pasted text");
            }
        }
        var text = String.join("\n", CapacityReport.create("Mixer", independent.output(), torch,
                new StockPlan(1, List.of(1, 0)), Function.identity(), n -> List.of("oil " + n)).lines());
        c.contains(text, "no guarantee", "English disclaimer");
        c.contains(text, "95% → 0", "show zero below threshold");
        c.contains(text, "even one", "explain zero");
        c.contains(text, "oil 1", "show unchecked requirements");
        Messages.setLanguage("zh_cn");
    }

    private static void specialInputs(Checks c) {
        String ingredient = "{\"tag\":\"c:ingots/a\"}";
        String compound = """
                {"type":"neoforge:compound","children":[{"item":"sample:a"},{"tag":"sample:alt"}]}
                """;
        for (String key : List.of("children", "ingredients")) {
            String json = ProcessTests.MIX.replace(ingredient, compound.replace("children", key));
            c.equal(List.of("#sample:alt", "sample:a"), run(json).materials().getFirst().alternatives(),
                    "one compound group for " + key);
        }
        String block = "{\"type\":\"neoforge:block_tag\",\"tag\":\"sample:blocks\"}";
        c.equal(List.of("@sample:blocks"), run(ProcessTests.MIX.replace(ingredient, block)).materials()
                .getFirst().alternatives(), "block tag resolved independently of item tag");
        String fluid = "{\"type\":\"neoforge:tag\",\"tag\":\"c:milk\",\"amount\":250}";
        var milk = run(ProcessTests.MIX.replace(ingredient, fluid));
        c.equal(List.of("另备流体  ~#c:milk 750 mB"), milk.separate().apply(3), "fluid tag scales");
        c.equal(1, milk.materials().size(), "fluid excluded from inventory");
        String potion = """
                {"type":"neoforge:components","amount":25,"fluids":"create:potion",
                 "components":{"create:potion_fluid_bottle_type":"regular",
                 "minecraft:potion_contents":{"potion":"minecraft:night_vision"}}}
                """;
        c.equal(List.of("另备流体  普通药水 minecraft:night_vision 100 mB"),
                run(ProcessTests.MIX.replace(ingredient, potion)).separate().apply(4), "retain exact potion type");
        for (String unknown : List.of(compound.replace("compound", "intersection"),
                compound.replace("item", "components"), fluid.replace("neoforge:tag", "custom:tag"),
                potion.replace("regular", "splash"), potion.replace("\"potion\":", "\"duration\":1,\"potion\":"))) {
            boolean rejected = false;
            try { run(ProcessTests.MIX.replace(ingredient, unknown)); } catch (IllegalArgumentException e) { rejected = true; }
            c.isTrue(rejected, "do not ignore special restrictions");
        }
    }
}

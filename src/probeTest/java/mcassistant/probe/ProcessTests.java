package mcassistant.probe;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mcassistant.core.Messages;
import mcassistant.core.local.CreateProcess;
import mcassistant.core.local.RecipeQuery;

import java.util.List;
import java.util.function.Function;

final class ProcessTests {
    private static final String MIX = """
        {"type":"create:mixing","heat_requirement":"heated",
         "ingredients":[{"tag":"c:ingots/a"},{"item":"sample:b"}],
         "results":[{"count":2,"id":"sample:alloy"}]}
        """;
    private static final String SEQUENCE = """
        {"type":"create:sequenced_assembly","ingredient":{"tag":"c:plates/base"},"loops":5,
         "sequence":[
            {"type":"create:deploying","ingredients":[{"item":"sample:incomplete"},{"item":"sample:part"}]},
            {"type":"create:filling","ingredients":[{"item":"sample:incomplete"},
                {"type":"neoforge:single","fluid":"sample:oil","amount":200}]},
            {"type":"create:pressing","ingredients":[{"item":"sample:incomplete"}]}],
         "results":[{"id":"sample:alloy","chance":120},{"id":"sample:b","chance":29},{"id":"sample:c"}]}
        """;

    private static String describe(String json, int amount) {
        JsonObject data = JsonParser.parseString(json).getAsJsonObject();
        return String.join("\n", CreateProcess.describe(data, "sample:alloy", amount, Function.identity()));
    }

    static void run(Checks c) {
        Messages.setLanguage("zh_cn");
        c.equal("", CreateProcess.machine("other:mixing"), "no foreign machine names");
        String brass = describe(MIX, 17);
        for (String fact : List.of("加热", "工作盆", "动力搅拌器", "9 次 = 18", "#c:ingots/a ×9", "sample:b ×9"))
            c.contains(brass, fact, "mixing " + fact);
        String mechanism = describe(SEQUENCE, 10);
        for (String fact : List.of("80%", "10 次尝试", "不保证", "5 轮", "sample:part ×50", "10000 mB",
                "1. 机械手", "2. 注液器", "3. 动力冲压机", "#c:plates/base ×10"))
            c.contains(mechanism, fact, "weighted assembly " + fact);
        c.notContains(mechanism, "incomplete", "intermediate item not an external input");
        String byproduct = describe(MIX.replace("\"id\":\"sample:alloy\"}",
                "\"id\":\"sample:alloy\"},{\"id\":\"sample:bonus\",\"chance\":0.25}"), 17);
        c.contains(byproduct, "sample:bonus ×1 (25%)", "byproduct is per craft");
        c.notContains(byproduct, "尝试", "byproduct does not affect guaranteed output");
        String keep = describe(MIX.replace("\"heat_requirement\":\"heated\"", "\"keep_held_item\":true"), 17);
        c.contains(keep, "保留手持物 sample:b ×1", "reusable tool is not multiplied");
        c.contains(describe(SEQUENCE.replace("\"loops\":5,", ""), 1), "1 轮", "default one cycle");
        c.contains(describe(MIX.replace("\"count\":2", "\"chance\":0.125"), 1), "12.5%", "independent drop");
        c.contains(describe(MIX.replace("heated", "superheated"), 2), "超级加热", "superheated distinguished");
        for (String bad : List.of(MIX.replace("heated", "mystery"), MIX.replace("mixing", "foreign"),
                MIX.replace("sample:alloy", "sample:other"), MIX.replace("count\":2", "count\":0"),
                MIX.replace("count\":2", "chance\":2.0"), MIX.replace("tag\"", "components\""),
                SEQUENCE.replace("pressing", "custom"), SEQUENCE.replace("loops\":5", "loops\":0"),
                SEQUENCE.replace("loops\":5", "loops\":2147483647"),
                SEQUENCE.replace("chance\":29", "chance\":-1"))) {
            boolean rejected = false;
            try { describe(bad, 10); } catch (RuntimeException e) { rejected = true; }
            c.isTrue(rejected, "unknown or unsafe machine data rejected");
        }
        Messages.setLanguage("en_us");
        for (String fact : List.of("Mixer", "Basin", "Heated", "9 batches = 18"))
            c.contains(describe(MIX, 17), fact, "English process " + fact);
        c.contains(describe(SEQUENCE, 10), "Output not guaranteed", "English probability warning");
        Messages.setLanguage("zh_cn");

        c.equal(new RecipeQuery(RecipeQuery.Kind.STOCK, "火把", 65, 1),
                RecipeQuery.parse("我想做 65 支火把，还缺什么？"), "localized shortage question");
        c.equal(new RecipeQuery(RecipeQuery.Kind.PROCESS, "黄铜锭", 17, 1),
                RecipeQuery.parse("17个黄铜锭怎么加工"), "localized machine question");
        c.equal(new RecipeQuery(RecipeQuery.Kind.PLAN, "活塞", 17, 1),
                RecipeQuery.parse("做17个活塞需要多少材料"), "localized plan question");
        for (String s : List.of("做65支火把还缺什么", "缺料", "工序 2 主手",
                "缺料 0 石头", "missing 10000 stone", "process 9 sample:alloy"))
            c.isTrue(RecipeQuery.privateShortcut(s), "private routing " + s);
        for (String s : List.of("give me 2 diamonds", "做两组火把", "配方 活塞", "JEI 有什么用？", "jei tutorial", "材料 18 铁锭",
                "把时间改成白天", "how do I craft a torch?", "做3组火把还缺什么"))
            c.isTrue(!RecipeQuery.privateShortcut(s), "preserve other questions " + s);
        for (String s : List.of("jei", "jeiuses")) {
            var q = RecipeQuery.parse(s + " create:shaft");
            c.equal("/ai local " + s + " create:shaft", q.command(), "JEI safe link");
            c.equal("", RecipeQuery.parse(s + " a:b /say unsafe").command(), "JEI reject forged ID");
        }
    }
}

package mcassistant.probe;

import com.google.gson.JsonParser;
import mcassistant.core.Messages;
import mcassistant.core.local.BatchChance;
import mcassistant.core.local.CreateProcess;
import mcassistant.core.local.RecipeQuery;

import java.util.List;
import java.util.function.Function;

final class SupplyTests {
    private static CreateProcess.Supplies read(String json, int amount, int percent) {
        return CreateProcess.supplies(JsonParser.parseString(json).getAsJsonObject(), "sample:alloy", amount,
                Function.identity(), percent);
    }

    // Independent reference: evolve the number of successes after each trial, absorbing at k.
    private static int reference(int k, int rolls, double chance, int percent) {
        double[] mass = new double[k + 1];
        mass[0] = 1;
        for (int batch = 1; batch <= 10000; batch++) {
            for (int roll = 0; roll < rolls; roll++) {
                mass[k] += mass[k - 1] * chance;
                for (int i = k - 1; i > 0; i--) mass[i] = mass[i] * (1 - chance) + mass[i - 1] * chance;
                mass[0] *= 1 - chance;
            }
            if (mass[k] >= percent / 100.0 - 1e-14) return batch;
        }
        throw new AssertionError("Reference limit");
    }

    private static int attempts(int k, int per, double p, int percent) {
        return BatchChance.estimate(k, per, p, percent).batches();
    }

    private static void batchQuestions(Checks c) {
        c.equal(new RecipeQuery(RecipeQuery.Kind.STOCK, "火把", 192, 1),
                RecipeQuery.parse("每批64支火把，做3批还缺什么？"), "batch stock total");
        c.equal(new RecipeQuery(RecipeQuery.Kind.SUPPLY, "精密构件", 20, 1),
                RecipeQuery.parse("每批 10 个精密构件, 做 2 批怎么备料？"), "batch supplies with spaces");
        c.equal(new RecipeQuery(RecipeQuery.Kind.PROCESS, "sample:part_2", 9999, 1),
                RecipeQuery.parse("每批3333个sample:part_2，做3批如何加工"), "digits in ID and maximum target");
        String plan = "每批4个木棍，做5批需要多少材料？";
        c.equal(new RecipeQuery(RecipeQuery.Kind.PLAN, "木棍", 20, 1), RecipeQuery.parse(plan), "batch plan");
        c.isTrue(RecipeQuery.privateShortcut(plan), "batch plan stays local");
        for (String input : List.of("每批0支火把，做1批还缺什么", "每批1支火把，做0批怎么备料",
                "每批100支火把，做100批材料够吗", "每批9999999999支火把，做2批怎么加工")) {
            c.isTrue(RecipeQuery.privateShortcut(input) && RecipeQuery.parse(input).error() != null,
                    "invalid batch stays local " + input);
        }
        for (String input : List.of("每批64支火把做3批还缺什么", "每批2组火把，做3批还缺什么",
                "每批64支火把，做3批", "每批1个" + "木".repeat(200) + "，做2批还缺什么")) {
            c.isTrue(RecipeQuery.natural(input) == null, "avoid guessing incomplete batch " + input);
        }
    }

    static void run(Checks c) {
        batchQuestions(c);
        for (int k : new int[]{1, 2, 3, 10, 17, 40}) {
            for (int per : new int[]{1, 2, 4, 64}) {
                for (double p : new double[]{0.025, 0.1, 0.5, 0.8, 0.9, 0.95, 0.99, 1}) {
                    for (int percent : new int[]{90, 95, 99}) {
                        int n = reference(k, per, p, percent);
                        c.equal(n, attempts(k, per, p, percent),
                                "binomial target " + k + " rolls " + per + " p " + p + " confidence " + percent);
                        c.isTrue(BatchChance.supported(n, per, p, percent) >= k
                                        && BatchChance.supported(n - 1, per, p, percent) < k,
                                "reverse estimate crosses the reference boundary at " + n + " for " + k);
                    }
                }
            }
        }
        c.equal(12591, attempts(9999, 1, 0.8, 95), "large target does not underflow");
        c.equal(998576, attempts(1, 1, 0.000003, 95), "near attempt cap");
        c.equal(1, attempts(9999, Integer.MAX_VALUE, 0.1, 99), "large independent output stack");
        for (Runnable action : List.<Runnable>of(
                () -> attempts(1, 0, 1, 95),
                () -> attempts(0, 1, 0.5, 95),
                () -> attempts(10000, 1, 0.5, 95),
                () -> attempts(1, 1, 0.5, 100),
                () -> attempts(1, 1, Double.NaN, 95),
                () -> attempts(1, 1, 1.1, 95),
                () -> attempts(1, 1, 0, 95))) {
            boolean rejected = false;
            try { action.run(); } catch (IllegalArgumentException e) { rejected = true; }
            c.isTrue(rejected, "reject invalid yield inputs");
        }
        boolean limited = false;
        try { attempts(1, 1, 0.000002, 95); }
        catch (BatchChance.TooManyAttempts e) { limited = true; }
        c.isTrue(limited, "rare outputs never trigger unbounded work");
        Messages.setLanguage("zh_cn");
        String sequence = ProcessTests.SEQUENCE, mix = ProcessTests.MIX;
        var result = read(sequence, 10, 95);
        c.equal(16, result.batches(), "16 attempts for 10 at 80% yields over 95%");
        c.isTrue(result.probabilistic(), "probability selector visible");
        c.contains(result.summary(), "97.33%", "actual estimate at the chosen batch count");
        c.contains(result.summary(), "非保底", "estimate disclaimer");
        c.equal(List.of(new CreateProcess.Demand(List.of("#c:plates/base"), 16),
                new CreateProcess.Demand(List.of("sample:part"), 80)), result.materials(), "no intermediate or fluid stock");
        c.equal(List.of("另备流体  ~sample:oil 16000 mB"), result.separate(), "fluid across rounds");
        c.equal(15, read(sequence, 10, 90).batches(), "90 percent target");
        c.equal(18, read(sequence, 10, 99).batches(), "99 percent target");
        c.equal(16, read(sequence.replace("\"chance\":120", "\"count\":2,\"chance\":120"), 19, 95).batches(),
                "assembly chooses an entire result stack");
        c.equal(30, read(mix.replace("\"count\":2", "\"count\":2,\"chance\":0.125"), 4, 95).batches(),
                "processing rolls each item independently");
        c.equal(9, read(mix, 17, 95).batches(), "round up guaranteed output");
        c.isTrue(!read(mix, 17, 95).probabilistic(), "no selector for guaranteed outputs");
        var kept = read(mix.replace("\"heat_requirement\":\"heated\"", "\"keep_held_item\":true"), 17, 95);
        c.equal(List.of("保留工具  sample:b ×1"), kept.separate(), "reusable tool counted once");
        c.equal(1, kept.materials().size(), "tool never consumes stock");
        String either = mix.replace("{\"tag\":\"c:ingots/a\"},{\"item\":\"sample:b\"}",
                "[{\"tag\":\"c:a\"},{\"item\":\"sample:b\"}],[{\"item\":\"sample:b\"},{\"tag\":\"c:a\"}]");
        c.equal(List.of(new CreateProcess.Demand(List.of("#c:a", "sample:b"), 18)), read(either, 17, 95).materials(),
                "same alternatives in different orders merge");
        var repeat = read(sequence.replace("{\"type\":\"create:pressing\",\"ingredients\":[{\"item\":\"sample:incomplete\"}]}",
                "{\"type\":\"create:deploying\",\"ingredients\":[{\"item\":\"sample:incomplete\"},{\"item\":\"sample:part\"}]}"), 10, 95);
        c.equal(160, repeat.materials().get(1).count(), "repeated assembly input merged");
        for (String bad : List.of(sequence.replace("loops\":5", "loops\":2147483647"),
                mix.replace("item\"", "components\""), mix.replace("sample:alloy", "sample:wrong"),
                mix.replace("\"count\":2", "\"chance\":0"))) {
            boolean rejected = false;
            try { read(bad, 10, 95); } catch (RuntimeException e) { rejected = true; }
            c.isTrue(rejected, "no partial list for special ingredients, overflow or unrelated result");
        }
        var q = new RecipeQuery(RecipeQuery.Kind.SUPPLY, "create:precision_mechanism", 10, 2);
        c.equal(q, RecipeQuery.parse("备料 10 create:precision_mechanism #2"), "supply page");
        c.equal(q, RecipeQuery.parse("SUPPLIES 10 create:precision_mechanism #2"), "English supplies page");
        c.equal("/ai local 备料 10 create:precision_mechanism #2", q.command(), "safe supply button");
        c.equal("", RecipeQuery.parse("备料 2 a:b /say unsafe").command(), "untrusted target blocked");
        c.equal(new RecipeQuery(RecipeQuery.Kind.SUPPLY, "精密构件", 10, 1),
                RecipeQuery.parse("做10个精密构件怎么备料？"), "natural supply request");
        for (String text : List.of("备料", "备料 0 金板", "supplies 10000 a:b", "备料 10 主手 #0", "supplies 90000000000 x")) {
            c.isTrue(RecipeQuery.privateShortcut(text), "private on malformed input " + text);
            c.isTrue(RecipeQuery.parse(text).error() != null, "invalid supplies " + text);
        }
        c.isTrue(RecipeQuery.privateShortcut("做10个精密构件怎么备料？"), "natural supply request stays private");
        c.isTrue(!RecipeQuery.privateShortcut("备料箱怎么用"), "avoid matching other words");
        Messages.setLanguage("en_us");
        c.equal("/ai local supplies 10 create:precision_mechanism #2", q.command(), "English safe link");
        c.contains(read(sequence, 10, 95).summary(), "no guarantee", "English estimate disclaimer");
        Messages.setLanguage("zh_cn");
    }
}

package mcassistant.probe;

import mcassistant.core.local.CraftPlan;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.local.StockPlan;

import java.util.List;
import java.util.Random;

final class StockTests {
    private record Stack(String type, int count) {}

    private static StockPlan allocate(CraftPlan<String> plan, Stack... stacks) {
        return StockPlan.calculate(plan, List.of(stacks), Stack::count, (tag, stack) -> tag.contains(stack.type()));
    }

    static void run(Checks c) {
        var torch = CraftPlan.calculate(65, 4, 1, List.of("CF", "S"));
        c.equal(new StockPlan(7, List.of(7, 10)), allocate(torch,
                new Stack("C", 6), new Stack("F", 4), new Stack("S", 7)), "mixed fuels count once");
        c.equal(new StockPlan(0, List.of(17, 17)), allocate(torch), "empty inventory");
        var wood = CraftPlan.calculate(1, 1, 2, List.of("AB", "A"));
        c.equal(new StockPlan(1, List.of(0, 0)), allocate(wood, new Stack("A", 1), new Stack("B", 1)),
                "move A to its specific slot");
        var one = allocate(wood, new Stack("A", 1));
        c.equal(1, one.missing().stream().mapToInt(i -> i).sum(), "shared A cannot count twice");
        c.equal(0, one.readyCrafts(), "not enough for a complete batch");
        var max = CraftPlan.calculate(9999, 1, 3, java.util.Collections.nCopies(9, "A"));
        c.equal(new StockPlan(7, List.of(89927)), allocate(max, new Stack("A", 64)), "bulk target");
        // Independent exhaustive search on small overlapping ingredient sets.
        var random = new Random(73);
        for (int i = 0; i < 160; i++) {
            var inputs = random.ints(4, 0, 6).mapToObj(List.of("A", "B", "C", "AB", "AC", "ABC")::get).toList();
            int a = random.nextInt(4), b = random.nextInt(4), d = random.nextInt(4);
            var plan = CraftPlan.calculate(2, 1, 0, inputs);
            var result = allocate(plan, new Stack("A", a), new Stack("B", b), new Stack("C", d));
            int deficit = brute(inputs, 8, a, b, d);
            c.equal(deficit, result.missing().stream().mapToInt(n -> n).sum(), "minimum shopping list " + i);
            c.equal(deficit == 0 ? 2 : brute(inputs, 4, a, b, d) == 0 ? 1 : 0, result.readyCrafts(),
                    "whole crafts " + i);
            var unit = CraftPlan.calculate(1, 1, 0, inputs);
            var capacity = StockPlan.capacity(unit, List.of(new Stack("A", a), new Stack("B", b), new Stack("C", d)),
                    Stack::count, (tag, stack) -> tag.contains(stack.type()));
            int runs = 0;
            while (brute(inputs, (runs + 1) * 4, a, b, d) == 0) runs++;
            c.equal(runs, capacity.readyCrafts(), "maximum completed crafts " + i);
            c.equal(brute(inputs, (runs + 1) * 4, a, b, d), capacity.missing().stream().mapToInt(n -> n).sum(),
                    "smallest extra purchase for one more run " + i);
        }
        for (String verb : List.of("缺料", "missing", "工序", "process")) {
            var q = RecipeQuery.parse(verb + " 17 create:shaft #2");
            c.equal(17, q.amount(), "amount " + verb);
            c.equal(2, q.page(), "page " + verb);
            c.equal(q, RecipeQuery.parse(q.command().substring(10)), "safe link " + verb);
            c.equal(1, RecipeQuery.parse(verb + " held").amount(), "default quantity");
            c.isTrue(RecipeQuery.parse(verb + " 10000 held").error() != null, "reject out of range");
            c.isTrue(RecipeQuery.parse(verb + " 0").error() != null, "reject empty target");
        }
    }

    private static int brute(List<String> slots, int n, int a, int b, int c) {
        if (n == 0) return 0;
        String tag = slots.get((n - 1) % slots.size());
        int best = 1 + brute(slots, n - 1, a, b, c);
        if (a > 0 && tag.contains("A")) best = Math.min(best, brute(slots, n - 1, a - 1, b, c));
        if (b > 0 && tag.contains("B")) best = Math.min(best, brute(slots, n - 1, a, b - 1, c));
        if (c > 0 && tag.contains("C")) best = Math.min(best, brute(slots, n - 1, a, b, c - 1));
        return best;
    }
}

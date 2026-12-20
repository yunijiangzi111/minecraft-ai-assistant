package mcassistant.core.local;

import static mcassistant.core.Messages.tr;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntFunction;

/** Private, one-step inventory estimate. Leave room for the title and the recipe ID in chat. */
public record CapacityReport(List<String> lines, long covered, long nextTarget) {
    public static <T> CapacityReport create(String machine, CreateProcess.Yield output, CraftPlan<T> oneRun,
                                           StockPlan stock, Function<T, String> label,
                                           IntFunction<List<String>> separate) {
        int runs = stock.readyCrafts();
        long covered = output.supported(runs, 95);
        List<String> lines = new ArrayList<>();
        lines.add(machine + tr("  ·  背包耗材够 ", "  ·  Inventory covers ") + runs + tr(" 次，未计返还", " runs, no returns"));
        if (output.chance() == 1) {
            lines.add(tr("每次 ", "Per run ") + output.supported(1, 95) + tr(" 个，共可做 ", "  ·  Total ")
                    + covered);
        } else if (runs > 0) {
            var mean = BigDecimal.valueOf(output.chance()).multiply(BigDecimal.valueOf((long) runs * output.rolls()))
                    .multiply(BigDecimal.valueOf(output.units()));
            String average = mean.compareTo(new BigDecimal("0.005")) < 0 ? "<0.01"
                    : mean.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
            lines.add(tr("平均产出 ", "Mean output ") + average + tr("  ·  独立估算，非保底", "  ·  Independent, no guarantee"));
            long at99 = output.supported(runs, 99);
            lines.add(tr("达标率 → 数量  ", "Confidence → quantity  ")
                    + "90% → " + display(output.supported(runs, 90)) + "  /  95% → " + display(covered)
                    + "  /  99% → " + display(at99));
            if (at99 == 0)
                lines.add(tr("0 表示连 1 件也未达到对应把握，仍可能成功。", "0 means even one item falls below that confidence."));
        }
        var extras = separate.apply(Math.max(1, runs));
        if (!extras.isEmpty()) {
            lines.add((runs == 0 ? tr("首批另需", "First run needs") : tr("以上批次另需", "For these runs"))
                    + tr("（未核对）", " (unchecked)"));
            lines.addAll(extras);
        }
        List<String> missing = new ArrayList<>();
        for (int i = 0; i < oneRun.materials().size(); i++) {
            int count = stock.missing().get(i);
            if (count > 0) missing.add(label.apply(oneRun.materials().get(i).ingredient()) + " ×" + count);
        }
        String prefix = runs == 0 ? tr("首批缺料  ", "First run needs  ") : tr("再做一次还缺  ", "One more run needs  ");
        for (int i = 0; i < missing.size(); i += 2) {
            lines.add((i == 0 ? prefix : "") + String.join("  /  ", missing.subList(i, Math.min(i + 2, missing.size()))));
        }
        if (lines.size() > 10) {
            lines.subList(9, lines.size()).clear();
            lines.add(tr("部分材料已省略，请核对原配方。", "Some inputs omitted. Check the recipe."));
        }
        // One more whole batch for fixed outputs, or the next attainable item/stack at 95%.
        long step = output.chance() == 1 ? output.supported(1, 95) : output.units();
        return new CapacityReport(List.copyOf(lines), covered, Math.addExact(covered, step));
    }

    public RecipeQuery.Link nextLink(String id, int page, boolean machine) {
        if (nextTarget < 1 || nextTarget > RecipeQuery.MAX_AMOUNT) return null;
        var kind = machine ? RecipeQuery.Kind.SUPPLY : RecipeQuery.Kind.STOCK;
        return new RecipeQuery.Link(tr("备到 ", "Plan for ") + nextTarget,
                new RecipeQuery(kind, id, (int) nextTarget, page));
    }

    private static String display(long quantity) {
        return quantity >= RecipeQuery.MAX_AMOUNT ? "≥" + RecipeQuery.MAX_AMOUNT : Long.toString(quantity);
    }
}

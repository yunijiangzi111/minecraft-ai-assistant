package mcassistant.core.local;

import static mcassistant.core.Messages.tr;

import mcassistant.core.local.RecipeQuery.Kind;
import mcassistant.core.local.RecipeQuery.Link;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntFunction;

/** Compare independent plans. Evaluate at most one page on the client thread. */
public final class PlanComparison {
    private static final int PAGE_SIZE = 4;
    private PlanComparison() {}

    public record Cost(String name, int ready, int runs, long missing, boolean separate, boolean random,
                       String shortage) {
        public Cost(String name, int ready, int runs, long missing, boolean separate, boolean random) {
            this(name, ready, runs, missing, separate, random, "");
        }

        public static Cost summarize(String name, StockPlan stock, int runs, boolean separate, boolean random,
                                     IntFunction<String> label) {
            long total = 0;
            int biggest = -1;
            for (int i = 0; i < stock.missing().size(); i++) {
                int n = stock.missing().get(i);
                total += n;
                if (n > 0 && (biggest < 0 || n > stock.missing().get(biggest))) biggest = i;
            }
            String preview = "";
            if (biggest >= 0) {
                String item = label.apply(biggest);
                if (item.codePointCount(0, item.length()) > 26) item = item.substring(0, item.offsetByCodePoints(0, 25)) + "…";
                int count = stock.missing().get(biggest);
                preview = item + " ×" + count + (count == total ? "" : tr(" 等", " + more"));
            }
            return new Cost(name, stock.readyCrafts(), runs, total, separate, random, preview);
        }
    }
    private record Choice(Kind kind, int index, Cost cost) {}

    public static LocalAnswer page(RecipeQuery query, String id, String name, int crafts, int machines,
                                   IntFunction<Cost> craft, IntFunction<Cost> machine) {
        int total = Math.addExact(crafts, machines);
        int pages = Math.ceilDiv(total, PAGE_SIZE);
        if (total == 0) return LocalAnswer.unavailable(name + tr(" 没有可比较的工作台或机械动力方案。",
                " has no crafting or Create plans to compare."));
        if (query.page() < 1 || query.page() > pages)
            return LocalAnswer.unavailable(tr("对比页可选 #1 至 #", "Choose comparison page #1 to #") + pages);
        // Interleave plans so even a long list of crafting recipes won't hide the first machine.
        int offset = (query.page() - 1) * PAGE_SIZE;
        int pairs = Math.min(crafts, machines);
        List<Choice> rows = new ArrayList<>();
        for (int pos = offset; pos < total && rows.size() < PAGE_SIZE; pos++) {
            boolean paired = pos < 2 * pairs;
            boolean crafting = paired ? pos % 2 == 0 : crafts > machines;
            int index = (paired ? pos / 2 : pos - pairs) + 1;
            Cost cost;
            try {
                cost = (crafting ? craft : machine).apply(index);
            } catch (RuntimeException e) {
                // Retain an unreadable recipe on its original page with a working detail link.
                cost = null;
            }
            rows.add(new Choice(crafting ? Kind.STOCK : Kind.SUPPLY, index, cost));
        }
        rows.sort(Comparator.comparingLong((Choice r) -> r.cost == null ? Long.MAX_VALUE : r.cost.missing)
                .thenComparing(r -> r.cost != null && r.cost.separate));
        List<String> lines = new ArrayList<>();
        List<Link> links = new ArrayList<>();
        lines.add(name + " ×" + query.amount() + tr("  ·  方案对比 ", "  ·  Compare ") + query.page() + "/" + pages);
        lines.add(tr("本页按缺少的物品总数排序，各方案独立核对。", "Page sorted by missing item count. Plans checked separately."));
        for (Choice row : rows) {
            String number = Integer.toString(links.size() + 1);
            links.add(new Link(number, new RecipeQuery(row.kind, id, query.amount(), row.index)));
            Cost cost = row.cost;
            String source = cost != null ? cost.name : row.kind == Kind.STOCK ? tr("工作台", "Crafting") : "Create";
            String prefix = number + ". " + source + " #" + row.index + "  ·  ";
            if (cost == null) {
                lines.add(prefix + tr("无法核对耗材", "Item estimate unavailable"));
                continue;
            }
            String status = cost.missing == 0 ? tr("耗材齐", "Items ready")
                    : tr("缺 ", "Short ") + cost.missing + tr(" 件", cost.missing == 1 ? " item" : " items")
                    + (cost.shortage.isBlank() ? "" : " (" + cost.shortage + ")");
            lines.add(prefix + status + "  ·  " + cost.ready + "/" + cost.runs + tr(" 次", " runs")
                    + (cost.random ? tr("（95% 估算）", " (95% target)") : "")
                    + (cost.separate ? tr("  ·  另核流体或工具", "  ·  Check fluid/tool") : ""));
        }
        lines.add(tr("点编号查看缺料或备料详情。", "Pick a number for the full material check."));
        if (query.page() > 1) links.add(link(tr("上页", "Prev"), id, query.amount(), query.page() - 1));
        if (query.page() < pages) links.add(link(tr("下页", "Next"), id, query.amount(), query.page() + 1));
        links.add(link(tr("重算", "Recheck"), id, query.amount(), query.page()));
        return new LocalAnswer(lines, null, links);
    }

    public static Link link(String label, String id, int amount, int page) {
        return new Link(label, new RecipeQuery(Kind.COMPARE, id, amount, page));
    }

    /** Return to the comparison page containing the current recipe, even after sorting. */
    public static Link forPlan(String id, int amount, int index, boolean machine, int otherCount) {
        int position = index <= otherCount ? (index - 1) * 2 + (machine ? 1 : 0) : index - 1 + otherCount;
        return link(tr("比方案", "Compare"), id, amount, position / PAGE_SIZE + 1);
    }
}

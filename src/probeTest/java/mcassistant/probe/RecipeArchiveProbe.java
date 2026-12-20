package mcassistant.probe;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mcassistant.core.Messages;
import mcassistant.core.local.CapacityReport;
import mcassistant.core.local.CraftPlan;
import mcassistant.core.local.CreateProcess;
import mcassistant.core.local.StockPlan;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.zip.ZipFile;

/** Optional offline check. Read recipe JSON only, without loading game or mod classes. */
public final class RecipeArchiveProbe {
    private static int comparisons;
    private static final Map<String, Integer> supported = new TreeMap<>();

    public static void main(String[] args) throws Exception {
        int skipped = 0;
        try (var zip = new ZipFile(args[0])) {
            for (var entry : zip.stream().filter(e -> e.getName().startsWith("data/create/recipe/")
                    && e.getName().endsWith(".json")).toList()) {
                JsonObject recipe;
                try (var reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
                    recipe = JsonParser.parseReader(reader).getAsJsonObject();
                }
                String type = recipe.get("type").getAsString();
                if (CreateProcess.machine(type).isEmpty() || type.equals("create:mechanical_crafting")) continue;
                var first = recipe.getAsJsonArray("results").get(0).getAsJsonObject();
                if (!first.has("id") || first.has("components") || first.has("amount")) {
                    skipped++;
                    continue;
                }
                String target = first.get("id").getAsString();
                for (String language : List.of("zh_cn", "en_us")) {
                    Messages.setLanguage(language);
                    try {
                        check(recipe, target, entry.getName());
                    } catch (RuntimeException e) {
                        throw new IllegalStateException(entry.getName(), e);
                    }
                }
                supported.merge(type, 1, Integer::sum);
            }
        }
        if (supported.isEmpty()) throw new AssertionError("No Create recipes found");
        System.out.println(supported);
        System.out.println("Item-output recipes checked: " + supported.values().stream().mapToInt(n -> n).sum()
                + ", excluded primary outputs: " + skipped + ", comparisons: " + comparisons);
    }

    private static void check(JsonObject recipe, String id, String path) {
        var run = CreateProcess.oneRun(recipe, id, Function.identity());
        for (int n : new int[]{1, 17, 128}) {
            for (int confidence : new int[]{90, 95, 99}) {
                var forward = CreateProcess.supplies(recipe, id, n, Function.identity(), confidence);
                int batches = forward.batches();
                require(run.output().supported(batches, confidence) >= n, path);
                require(run.output().supported(batches - 1, confidence) < n, path);
                require(run.separate().apply(batches).equals(forward.separate()), path);
                var scaled = run.materials().stream().map(m -> new CreateProcess.Demand(m.alternatives(),
                        Math.multiplyExact(m.count(), batches))).toList();
                require(scaled.equals(forward.materials()), path);
                comparisons++;
            }
        }
        if (run.materials().isEmpty()) return;
        // Synthetic inventory: one distinct stack per normalized input group, exactly 16 runs.
        var inputs = new ArrayList<CraftPlan.Material<List<String>>>();
        for (var part : run.materials()) inputs.add(new CraftPlan.Material<>('-', part.alternatives(), part.count()));
        var plan = new CraftPlan<>(1, 0, List.copyOf(inputs), List.of());
        var stock = StockPlan.capacity(plan, run.materials(), part -> part.count() * 16,
                (group, part) -> group.equals(part.alternatives()));
        require(stock.readyCrafts() == 16, path);
        require(stock.missing().equals(run.materials().stream().map(CreateProcess.Demand::count).toList()), path);
        var report = CapacityReport.create(run.machine(), run.output(), plan, stock,
                group -> group.getFirst(), run.separate()).lines();
        require(!report.isEmpty() && report.size() <= 10, path);
        if (path.endsWith("/precision_mechanism.json") || path.endsWith("/sturdy_sheet.json")
                || path.endsWith("/mixing/brass_ingot.json"))
            System.out.println(path + "\n" + String.join("\n", report));
    }

    private static void require(boolean ok, String path) {
        if (!ok) throw new AssertionError(path);
    }
}

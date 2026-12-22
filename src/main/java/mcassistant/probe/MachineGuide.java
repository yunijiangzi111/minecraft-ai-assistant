package mcassistant.probe;

import static mcassistant.core.Messages.tr;
import static mcassistant.probe.LocalKnowledge.displayName;
import static mcassistant.probe.LocalKnowledge.itemId;

import com.mojang.serialization.JsonOps;
import mcassistant.core.local.BatchChance;
import mcassistant.core.local.CapacityReport;
import mcassistant.core.local.CreateProcess;
import mcassistant.core.local.LocalAnswer;
import mcassistant.core.local.PlanComparison;
import mcassistant.core.local.StockPlan;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.local.RecipeQuery.Kind;
import mcassistant.core.local.RecipeQuery.Link;
import mcassistant.probe.LocalKnowledge.RecipeMatch;
import mcassistant.ui.ProcessScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapedRecipe;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Optional Create adapter. Uses the connected world's recipes, without linking against Create. */
final class MachineGuide {
    private MachineGuide() {}

    private static String type(RecipeMatch match) {
        try {
            return String.valueOf(BuiltInRegistries.RECIPE_SERIALIZER.getKey(match.holder().value().getSerializer()));
        } catch (RuntimeException e) {
            return "";
        }
    }

    static boolean supported(RecipeMatch match) {
        return !CreateProcess.machine(type(match)).isEmpty();
    }

    static boolean supported(List<RecipeMatch> matches) {
        return matches.stream().anyMatch(MachineGuide::supported);
    }

    static ProcessScreen.Plans plans(Item item, List<RecipeMatch> matches) {
        var choices = matches.stream().filter(MachineGuide::supported).toList();
        if (choices.isEmpty()) return null;
        return new ProcessScreen.Plans(choices.size(), matches.stream().anyMatch(RecipeGuide::standardCraft),
                (amount, page) -> explain(item, new RecipeQuery(Kind.PROCESS, itemId(item), amount, page), matches).lines(),
                (amount, page, confidence) -> supplies(choices.get(page - 1), itemId(item), amount, confidence),
                page -> {
                    RecipeMatch choice = choices.get(page - 1);
                    if (!type(choice).equals("create:mechanical_crafting")
                            || !(choice.holder().value() instanceof ShapedRecipe shaped)
                            || shaped.getWidth() > 6 || shaped.getHeight() > 6) return null;
                    return new ProcessScreen.Grid(shaped.getWidth(), shaped.getHeight(),
                            List.copyOf(shaped.getIngredients()), choice.result().getCount());
                });
    }

    static Link link(String id, int amount) {
        return new Link(tr("查工序", "Process"), new RecipeQuery(Kind.PROCESS, id, amount, 1));
    }

    static LocalAnswer explain(Item target, RecipeQuery query, List<RecipeMatch> matches) {
        String id = itemId(target);
        var choices = matches.stream().filter(MachineGuide::supported).toList();
        Link recipes = new Link(tr("查看配方", "Recipes"), new RecipeQuery(Kind.RECIPE, id, 1, 1));
        if (choices.isEmpty()) {
            return new LocalAnswer(List.of(displayName(target) + tr(" 没有可读的机械动力主产物工序。",
                    " has no supported Create process as its primary output.")), null, List.of(recipes));
        }
        if (query.page() > choices.size()) return RecipeGuide.outOfRange(choices.size());
        RecipeMatch match = choices.get(query.page() - 1);
        String type = type(match);
        List<Link> links = RecipeGuide.navigation(query, id, choices.size());
        boolean supply = query.kind() == Kind.SUPPLY;
        boolean capacity = query.kind() == Kind.MACHINE_CAPACITY;
        if (!capacity) links.addFirst(new Link(supply ? tr("查工序", "Process") : tr("查备料", "Supplies"),
                new RecipeQuery(supply ? Kind.PROCESS : Kind.SUPPLY, id, query.amount(), query.page())));
        if (supply) links.addFirst(new Link(tr("重算", "Recheck"), new RecipeQuery(Kind.SUPPLY, id, query.amount(), query.page())));
        links.addFirst(new Link(capacity ? tr("重算", "Recheck") : tr("能加工多少", "Capacity"),
                new RecipeQuery(Kind.MACHINE_CAPACITY, id, 1, query.page())));
        int craftCount = (int) matches.stream().filter(RecipeGuide::standardCraft).count();
        if (choices.size() > 1 || craftCount > 0)
            links.add(PlanComparison.forPlan(id, query.amount(), query.page(), true, craftCount));
        if (capacity && craftCount > 0) {
            links.add(new Link(tr("工作台能做多少", "Craft capacity"), new RecipeQuery(Kind.CAPACITY, id, 1, 1)));
        }
        links.add(recipes);
        if (RecipeViewer.available()) links.add(new Link("JEI", new RecipeQuery(Kind.JEI, id, 1, 1)));
        List<String> lines = new ArrayList<>();
        lines.add((capacity ? displayName(target) : tr("目标  ", "Target  ") + displayName(target) + " ×" + query.amount())
                + tr("  ·  工序 ", "  ·  Process ")
                + query.page() + "/" + choices.size());
        try {
            if (capacity) {
                var report = capacity(match, id, type);
                lines.addAll(report.lines());
                var next = report.nextLink(id, query.page(), true);
                if (next != null) links.add(1, next);
            } else if (supply) {
                lines.addAll(supplies(match, id, query.amount(), 95).lines(95));
            } else if (type.equals("create:mechanical_crafting") && match.holder().value() instanceof ShapedRecipe shaped) {
                lines.addAll(mechanical(shaped, match.result().getCount(), query.amount()));
            } else {
                lines.addAll(CreateProcess.describe(encode(match), id, query.amount(), MachineGuide::name));
            }
        } catch (RuntimeException e) {
            lines.add(CreateProcess.machine(type) + tr("  ·  含特殊材料或结果，无法可靠换算。请核对原配方。",
                    "  ·  Unsupported ingredients or results. Check the original recipe."));
        }
        if (!capacity && !supply) lines.add(tr("配方来源  ", "From  ") + match.holder().id().getNamespace());
        return new LocalAnswer(lines, null, links);
    }

    private static com.google.gson.JsonObject encode(RecipeMatch match) {
        var ops = Minecraft.getInstance().level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        return Recipe.CODEC.encodeStart(ops, match.holder().value()).getOrThrow().getAsJsonObject();
    }

    private static CapacityReport capacity(RecipeMatch match, String id, String type) {
        if (type.equals("create:mechanical_crafting") && match.holder().value() instanceof ShapedRecipe shaped) {
            int perBatch = match.result().getCount();
            var pattern = pattern(shaped, perBatch, 1);
            return InventoryCheck.capacity(CreateProcess.machine(type), CreateProcess.Yield.fixed(perBatch),
                    SupplySheet.plan(1, pattern.counts()), runs -> List.of());
        }
        var run = CreateProcess.oneRun(encode(match), id, MachineGuide::name);
        if (run.materials().isEmpty()) {
            return new CapacityReport(List.of(run.machine(), tr("没有可消耗的物品输入，不能用背包估算次数。",
                    "No consumable item inputs. Inventory cannot determine capacity.")), 0, 0);
        }
        return InventoryCheck.capacity(run.machine(), run.output(), SupplySheet.plan(1, SupplySheet.counts(run.materials())),
                run.separate());
    }

    static PlanComparison.Cost cost(RecipeMatch match, String id, int amount, InventoryCheck.Snapshot snapshot) {
        var sheet = supplies(match, id, amount, 95, snapshot);
        if (sheet.batches() < 1 || sheet.parts().isEmpty()) return null;
        var stock = new StockPlan(sheet.ready(), sheet.parts().stream().map(SupplySheet.Part::missing).toList());
        return PlanComparison.Cost.summarize(sheet.machine(), stock, sheet.batches(),
                !sheet.separate().isEmpty(), sheet.probabilistic(), i -> sheet.parts().get(i).label());
    }

    private static SupplySheet supplies(RecipeMatch match, String id, int amount, int confidence) {
        return supplies(match, id, amount, confidence, InventoryCheck.capture());
    }

    private static SupplySheet supplies(RecipeMatch match, String id, int amount, int confidence,
                                        InventoryCheck.Snapshot snapshot) {
        String type = type(match);
        try {
            if (type.equals("create:mechanical_crafting") && match.holder().value() instanceof ShapedRecipe shaped) {
                int perBatch = match.result().getCount();
                var pattern = pattern(shaped, perBatch, amount);
                return SupplySheet.read(CreateProcess.machine(type) + "  " + shaped.getWidth() + "×" + shaped.getHeight(),
                        tr("加工 ", "Batches ") + pattern.batches() + tr(" 次，产出 ", ", yield ") + (long) pattern.batches() * perBatch,
                        false, pattern.batches(), pattern.counts(), List.of(), snapshot);
            }
            return SupplySheet.read(CreateProcess.supplies(encode(match), id, amount, MachineGuide::name, confidence), snapshot);
        } catch (BatchChance.TooManyAttempts e) {
            return new SupplySheet(CreateProcess.machine(type),
                    tr("预计超过 100 万次，请降低目标。", "Over 1,000,000 attempts. Lower the target."),
                    true, 0, 0, List.of(), List.of());
        } catch (RuntimeException e) {
            return new SupplySheet(CreateProcess.machine(type),
                    tr("含特殊材料或结果，请核对原配方。", "Special ingredients or output. Check the recipe."),
                    false, 0, 0, List.of(), List.of());
        }
    }

    private static String name(String key) {
        if (key.startsWith("@")) {
            var items = SupplySheet.blockItems(key);
            String label = displayName(items.getFirst());
            return items.size() == 1 ? label : label + tr(" 等 ", " (one of ") + items.size() + tr(" 种", ")");
        }
        if (key.startsWith("~#")) {
            var tag = TagKey.create(Registries.FLUID, ResourceLocation.parse(key.substring(2)));
            var members = BuiltInRegistries.FLUID.getTag(tag).orElseThrow();
            if (members.size() == 0) throw new IllegalArgumentException("Empty fluid tag");
            String label = members.get(0).value().getFluidType().getDescription().getString();
            return members.size() == 1 ? label : label + tr(" 等 ", " (one of ") + members.size() + tr(" 种", ")");
        }
        if (key.startsWith("~")) {
            var id = ResourceLocation.parse(key.substring(1));
            if (!BuiltInRegistries.FLUID.containsKey(id)) return id.toString();
            return BuiltInRegistries.FLUID.get(id).getFluidType().getDescription().getString();
        }
        if (key.startsWith("#")) {
            var tag = TagKey.create(Registries.ITEM, ResourceLocation.parse(key.substring(1)));
            var items = BuiltInRegistries.ITEM.getTag(tag).orElseThrow();
            if (items.size() == 0) throw new IllegalArgumentException("Empty tag");
            String label = displayName(items.get(0).value());
            return items.size() == 1 ? label : label + tr(" 等 ", " (one of ") + items.size() + tr(" 种", ")");
        }
        var id = ResourceLocation.parse(key);
        return BuiltInRegistries.ITEM.containsKey(id) ? displayName(BuiltInRegistries.ITEM.get(id)) : key;
    }

    // Unpacked mechanical crafter patterns cannot be re-encoded by the vanilla shaped recipe codec.
    private record Pattern(int batches, Map<Ingredient, Integer> counts, String rows) {}

    private static Pattern pattern(ShapedRecipe recipe, int perBatch, int target) {
        int width = recipe.getWidth(), height = recipe.getHeight();
        var slots = recipe.getIngredients();
        if (width < 1 || height < 1 || width > 9 || height > 9 || slots.size() != width * height || perBatch < 1)
            throw new IllegalArgumentException("Unrecognized pattern");
        int batches = 1 + (target - 1) / perBatch;
        Map<Ingredient, Integer> counts = new LinkedHashMap<>();
        StringBuilder pattern = new StringBuilder();
        for (int i = 0; i < slots.size(); i++) {
            if (i > 0 && i % width == 0) pattern.append(" / ");
            var input = slots.get(i);
            if (input.isEmpty()) pattern.append('-');
            else {
                if (input.isCustom() || input.getItems().length == 0) throw new IllegalArgumentException("Special ingredient");
                counts.merge(input, batches, Integer::sum);
                pattern.append((char) ('A' + new ArrayList<>(counts.keySet()).indexOf(input)));
            }
        }
        if (counts.isEmpty() || counts.size() > 16) throw new IllegalArgumentException("Unsupported pattern");
        return new Pattern(batches, counts, pattern.toString());
    }

    private static List<String> mechanical(ShapedRecipe recipe, int perBatch, int target) {
        var layout = pattern(recipe, perBatch, target);
        int batches = layout.batches();
        List<String> lines = new ArrayList<>();
        lines.add(CreateProcess.machine("create:mechanical_crafting") + "  " + recipe.getWidth() + "×" + recipe.getHeight()
                + tr("  ·  加工 ", "  ·  Batches ") + batches + tr(" 次，产出 ", ", yield ") + (long) batches * perBatch);
        lines.add(tr("逐行摆放（- 为空）  ", "Rows (- empty)  ") + layout.rows());
        List<String> inputs = new ArrayList<>();
        layout.counts().forEach((item, n) -> inputs.add((char) ('A' + inputs.size()) + " "
                + LocalKnowledge.describeIngredient(item, false) + " ×" + n));
        for (int i = 0; i < inputs.size(); i += 3)
            lines.add(String.join("  /  ", inputs.subList(i, Math.min(i + 3, inputs.size()))));
        return lines;
    }
}

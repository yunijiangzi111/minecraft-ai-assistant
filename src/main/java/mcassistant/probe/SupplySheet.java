package mcassistant.probe;

import static mcassistant.core.Messages.tr;

import mcassistant.core.local.CraftPlan;
import mcassistant.core.local.CreateProcess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Snapshot for one explicit supplies request. Does not retain stacks or inventory references. */
public record SupplySheet(String machine, String summary, boolean probabilistic, int ready, int batches,
                          List<Part> parts,
                          List<String> separate, String scope) {
    public SupplySheet(String machine, String summary, boolean probabilistic, int ready, int batches,
                       List<Part> parts, List<String> separate) {
        this(machine, summary, probabilistic, ready, batches, parts, separate, "");
    }

    public record Part(Ingredient ingredient, int required, int missing) {
        public String label() {
            return LocalKnowledge.describeIngredient(ingredient, false);
        }

        public String status() {
            return missing == 0 ? tr("已齐", "Ready") : tr("缺 ", "Need ") + missing;
        }

        public String allocated() {
            return (required - missing) + "/" + required;
        }
    }

    static SupplySheet read(CreateProcess.Supplies supplies, InventoryCheck.Snapshot snapshot) {
        return read(supplies.machine(), supplies.summary(), supplies.probabilistic(), supplies.batches(),
                counts(supplies.materials()), supplies.separate(), snapshot);
    }

    static Map<Ingredient, Integer> counts(List<CreateProcess.Demand> demands) {
        Map<Ingredient, Integer> counts = new LinkedHashMap<>();
        for (var demand : demands) {
            counts.merge(ingredient(demand.alternatives()), demand.count(), Math::addExact);
        }
        return counts;
    }

    static CraftPlan<Ingredient> plan(int batches, Map<Ingredient, Integer> counts) {
        var materials = new ArrayList<CraftPlan.Material<Ingredient>>();
        counts.forEach((input, required) -> materials.add(new CraftPlan.Material<>('-', input, required)));
        return new CraftPlan<>(batches, 0, List.copyOf(materials), List.of());
    }

    static SupplySheet read(String machine, String summary, boolean probabilistic, int batches,
                            Map<Ingredient, Integer> counts, List<String> separate, InventoryCheck.Snapshot snapshot) {
        var plan = plan(batches, counts);
        var materials = plan.materials();
        List<Part> parts = new ArrayList<>();
        int ready = 0;
        if (!materials.isEmpty()) {
            var stock = snapshot.read(plan);
            ready = stock.readyCrafts();
            for (int i = 0; i < materials.size(); i++) {
                var material = materials.get(i);
                parts.add(new Part(material.ingredient(), material.required(), stock.missing().get(i)));
            }
        }
        return new SupplySheet(machine, summary, probabilistic, ready, batches, List.copyOf(parts), separate, snapshot.scope());
    }

    public String coverage() {
        if (parts.isEmpty()) return "";
        return tr("背包物品够 ", "Items for ") + ready + "/" + batches + tr(" 次  ·  不计返还", " runs  ·  No returns");
    }

    public List<String> lines(int confidence) {
        var lines = new ArrayList<String>();
        lines.add(machine);
        lines.add(summary + (probabilistic && batches > 0
                ? tr("（独立估算，目标 ≥", " (independent rolls, target ≥") + confidence + tr("%）", "%)") : ""));
        if (!parts.isEmpty()) { lines.add(scope); lines.add(coverage()); }
        for (var part : parts) lines.add(part.status() + "  " + part.label() + "  " + part.allocated());
        lines.addAll(separate);
        if (lines.size() > 10) {
            lines.subList(9, lines.size()).clear();
            lines.add(tr("清单较长，请在「配方 → 工序 → 备料」中看完整列表。",
                    "Open Recipes > Steps > Supplies for the full list."));
        }
        return lines;
    }

    static List<Item> blockItems(String key) {
        var tag = TagKey.create(Registries.BLOCK, ResourceLocation.parse(key.substring(1)));
        var members = BuiltInRegistries.BLOCK.getTag(tag).orElseThrow();
        var items = new LinkedHashSet<Item>();
        for (var member : members) {
            Item item = member.value().asItem();
            if (item != Items.AIR) items.add(item);
        }
        if (items.isEmpty()) throw new IllegalArgumentException("Empty block tag");
        return List.copyOf(items);
    }

    private static Ingredient ingredient(List<String> alternatives) {
        var items = new LinkedHashSet<Item>();
        for (String key : alternatives) {
            if (key.startsWith("@")) {
                items.addAll(blockItems(key));
            } else if (key.startsWith("#")) {
                var tag = TagKey.create(Registries.ITEM, ResourceLocation.parse(key.substring(1)));
                var members = BuiltInRegistries.ITEM.getTag(tag).orElseThrow();
                for (var member : members) items.add(member.value());
            } else {
                var id = ResourceLocation.parse(key);
                if (!BuiltInRegistries.ITEM.containsKey(id)) throw new IllegalArgumentException("Unknown item");
                items.add(BuiltInRegistries.ITEM.get(id));
            }
        }
        if (items.isEmpty() || items.contains(Items.AIR)) throw new IllegalArgumentException("No usable item");
        return Ingredient.of(items.toArray(Item[]::new));
    }
}

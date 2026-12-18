package mcassistant.probe;

import static mcassistant.core.Messages.tr;
import static mcassistant.probe.LocalKnowledge.displayName;
import static mcassistant.probe.LocalKnowledge.itemId;

import com.mojang.serialization.JsonOps;
import mcassistant.core.local.CreateProcess;
import mcassistant.core.local.LocalAnswer;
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

    private static boolean supported(RecipeMatch match) {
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
        links.add(recipes);
        if (RecipeViewer.available()) links.add(new Link("JEI", new RecipeQuery(Kind.JEI, id, 1, 1)));
        List<String> lines = new ArrayList<>();
        lines.add(tr("目标  ", "Target  ") + displayName(target) + " ×" + query.amount() + tr("  ·  工序 ", "  ·  Process ")
                + query.page() + "/" + choices.size());
        try {
            if (type.equals("create:mechanical_crafting") && match.holder().value() instanceof ShapedRecipe shaped) {
                lines.addAll(mechanical(shaped, match.result().getCount(), query.amount()));
            } else {
                var ops = Minecraft.getInstance().level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
                var data = Recipe.CODEC.encodeStart(ops, match.holder().value()).getOrThrow().getAsJsonObject();
                lines.addAll(CreateProcess.describe(data, id, query.amount(), MachineGuide::name));
            }
        } catch (RuntimeException e) {
            lines.add(CreateProcess.machine(type) + tr("  ·  含特殊材料或结果，无法可靠换算。请核对原配方。",
                    "  ·  Unsupported ingredients or results. Check the original recipe."));
        }
        lines.add(tr("配方 ID  ", "Recipe ID  ") + match.holder().id());
        return new LocalAnswer(lines, null, links);
    }

    private static String name(String key) {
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
    private static List<String> mechanical(ShapedRecipe recipe, int perBatch, int target) {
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
        List<String> lines = new ArrayList<>();
        lines.add(CreateProcess.machine("create:mechanical_crafting") + "  " + width + "×" + height
                + tr("  ·  加工 ", "  ·  Batches ") + batches + tr(" 次，产出 ", ", yield ") + (long) batches * perBatch);
        lines.add(tr("逐行摆放（- 为空）  ", "Rows (- empty)  ") + pattern);
        List<String> inputs = new ArrayList<>();
        counts.forEach((item, n) -> inputs.add((char) ('A' + inputs.size()) + " "
                + LocalKnowledge.describeIngredient(item, false) + " ×" + n));
        for (int i = 0; i < inputs.size(); i += 3)
            lines.add(String.join("  /  ", inputs.subList(i, Math.min(i + 3, inputs.size()))));
        return lines;
    }
}

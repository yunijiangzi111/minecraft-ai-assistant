package mcassistant.probe;

import static mcassistant.core.Messages.tr;
import static mcassistant.probe.LocalKnowledge.displayName;
import static mcassistant.probe.LocalKnowledge.itemId;

import mcassistant.core.local.CraftPlan;
import mcassistant.core.local.CreateProcess;
import mcassistant.core.local.LocalAnswer;
import mcassistant.core.local.PlanComparison;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.local.RecipeQuery.Kind;
import mcassistant.core.local.RecipeQuery.Link;
import mcassistant.probe.LocalKnowledge.RecipeMatch;
import mcassistant.ui.CraftingScreen;
import mcassistant.ui.RecipeSearchScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/** Private recipe views. All game access is on the client thread. */
final class RecipeGuide {
    private static final int PAGE_SIZE = 5;
    private ClientPacketListener cachedConnection;
    private RecipeManager cachedManager;
    private Item cachedInput;
    private List<Item> outputs = List.of();

    void clear() {
        cachedConnection = null;
        cachedManager = null;
        cachedInput = null;
        outputs = List.of();
    }

    private static CraftingScreen.Plans plans(List<RecipeMatch> matches) {
        List<RecipeMatch> choices = matches.stream().filter(RecipeGuide::standardCraft).toList();
        return new CraftingScreen.Plans(choices.size(), page -> layout(choices.get(page - 1)));
    }

    LocalAnswer plan(Item target, RecipeQuery query, Function<Item, List<RecipeMatch>> recipes) {
        var matches = recipes.apply(target);
        var choices = plans(matches);
        String id = itemId(target);
        if (query.kind() == Kind.COMPARE) {
            var machines = matches.stream().filter(MachineGuide::supported).toList();
            return PlanComparison.page(query, id, displayName(target), choices.size(), machines.size(), page -> {
                var plan = choices.at().apply(page).calculate(query.amount());
                var stock = InventoryCheck.read(plan);
                return PlanComparison.Cost.summarize(tr("工作台", "Crafting"), stock, plan.crafts(), false, false,
                        i -> LocalKnowledge.describeIngredient(plan.materials().get(i).ingredient(), false));
            }, page -> MachineGuide.cost(machines.get(page - 1), id, query.amount()));
        }
        if (query.kind() == Kind.PROCESS || query.kind() == Kind.SUPPLY || query.kind() == Kind.MACHINE_CAPACITY)
            return MachineGuide.explain(target, query, matches);
        if (choices.size() == 0) {
            if (MachineGuide.supported(matches)) {
                if (query.kind() == Kind.CAPACITY)
                    return MachineGuide.explain(target, new RecipeQuery(Kind.MACHINE_CAPACITY, id, 1, query.page()), matches);
                if (query.kind() == Kind.STOCK)
                    return MachineGuide.explain(target, new RecipeQuery(Kind.SUPPLY, id, query.amount(), query.page()), matches);
                if (query.kind() == Kind.VIEW || query.kind() == Kind.PLAN)
                    return MachineGuide.explain(target, new RecipeQuery(Kind.PROCESS, id, query.amount(), query.page()), matches);
            }
            return new LocalAnswer(List.of(displayName(target) + tr(" 没有可换算的普通工作台配方。机器加工和动态配方请查原配方。",
                    " has no standard crafting plan. Check recipes for machine or dynamic outputs.")), null,
                    List.of(new Link(tr("查看配方", "Recipes"), new RecipeQuery(Kind.RECIPE, id, 1, 1))));
        }
        if (query.page() > choices.size()) return outOfRange(choices.size());
        List<Link> links = navigation(query, id, choices.size());
        links.add(new Link(tr("查用途", "Uses"), new RecipeQuery(Kind.USES, id, 1, 1)));
        if (RecipeViewer.available()) links.add(new Link("JEI", new RecipeQuery(Kind.JEI, id, 1, 1)));
        boolean capacity = query.kind() == Kind.CAPACITY;
        int machineCount = (int) matches.stream().filter(MachineGuide::supported).count();
        if (choices.size() > 1 || machineCount > 0)
            links.add(PlanComparison.forPlan(id, query.amount(), query.page(), false, machineCount));
        if (machineCount > 0) links.add(capacity
                ? new Link(tr("能加工多少", "Machine capacity"), new RecipeQuery(Kind.MACHINE_CAPACITY, id, 1, 1))
                : MachineGuide.link(id, query.amount()));
        List<String> lines = new ArrayList<>();
        lines.add(displayName(target) + (capacity ? "" : " ×" + query.amount()) + tr("  ·  方案 ", "  ·  Plan ")
                + query.page() + "/" + choices.size());
        try {
            var layout = choices.at().apply(query.page());
            var plan = layout.calculate(query.amount());
            if (capacity) {
                var report = InventoryCheck.capacity(tr("工作台", "Crafting"), CreateProcess.Yield.fixed(layout.result().getCount()),
                        plan, runs -> List.of());
                lines.addAll(report.lines());
                int view = report.covered() > RecipeQuery.MAX_AMOUNT ? 1 : (int) Math.max(1, report.covered());
                links.addFirst(new Link(tr("看图", "View"), new RecipeQuery(Kind.VIEW, id, view, query.page())));
                var next = report.nextLink(id, query.page(), false);
                if (next != null) links.addFirst(next);
                links.addFirst(new Link(tr("重算", "Recheck"), new RecipeQuery(Kind.CAPACITY, id, 1, query.page())));
                return new LocalAnswer(lines, null, links);
            }
            if (query.kind() == Kind.STOCK) {
                var stock = InventoryCheck.read(plan);
                lines.add(tr("背包可做 ", "Inventory covers ") + stock.readyCrafts() + "/" + plan.crafts()
                        + tr(" 次  ·  只看主背包和快捷栏，不计返还", " crafts  ·  Main inventory and hotbar, no returns"));
                for (int i = 0; i < plan.materials().size(); i++) {
                    var material = plan.materials().get(i);
                    int missing = stock.missing().get(i);
                    lines.add((missing == 0 ? tr("已齐", "Ready") : tr("缺 ", "Need ") + missing)
                            + "  " + LocalKnowledge.describeIngredient(material.ingredient(), false)
                            + "  " + (material.required() - missing) + "/" + material.required());
                }
                links.addFirst(new Link(tr("看图", "View"), new RecipeQuery(Kind.VIEW, id, query.amount(), query.page())));
            } else if (query.kind() == Kind.VIEW) {
                links.addFirst(new Link(tr("材料清单", "Materials"), new RecipeQuery(Kind.PLAN, id, query.amount(), query.page())));
                Minecraft game = Minecraft.getInstance();
                var world = game.level;
                // Wait for the chat screen to close before opening the read-only view.
                game.tell(() -> {
                    if (world == game.level && game.player != null && !game.player.isDeadOrDying()
                            && (game.screen == null || game.screen instanceof ChatScreen
                            || game.screen instanceof RecipeSearchScreen)) {
                        game.setScreen(new CraftingScreen(layout, query.amount(), query.page(), choices,
                                item -> plans(recipes.apply(item))));
                    }
                });
            } else {
                appendPlan(lines, layout, plan, query.amount());
                links.addFirst(new Link(tr("看图", "View"), new RecipeQuery(Kind.VIEW, id, query.amount(), query.page())));
            }
            links.add(new Link(tr("能做多少", "Capacity"), new RecipeQuery(Kind.CAPACITY, id, 1, query.page())));
            links.addFirst(new Link(query.kind() == Kind.STOCK ? tr("重算", "Recheck") : tr("查缺料", "Missing"),
                    new RecipeQuery(Kind.STOCK, id, query.amount(), query.page())));
        } catch (RuntimeException e) {
            // A custom ingredient may not expose a stable list, or may have its own count semantics.
            lines.subList(1, lines.size()).clear();
            lines.add(tr("该配方含特殊或不可读材料，无法可靠换算。", "Cannot scale special or unreadable ingredients."));
            links.add(new Link(tr("查看配方", "Recipes"), new RecipeQuery(Kind.RECIPE, id, 1, 1)));
        }
        return new LocalAnswer(lines, null, links);
    }

    static boolean standardCraft(RecipeMatch match) {
        Class<?> type = match.holder().value().getClass();
        return type == ShapedRecipe.class || type == ShapelessRecipe.class;
    }

    private static CraftingScreen.Layout layout(RecipeMatch choice) {
        Recipe<?> recipe = choice.holder().value();
        int width = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : 0;
        List<Ingredient> slots = new ArrayList<>();
        for (Ingredient ingredient : recipe.getIngredients()) {
            if (ingredient.isCustom()) throw new IllegalArgumentException("Custom ingredient");
            if (!ingredient.isEmpty() && ingredient.getItems().length == 0) {
                throw new IllegalArgumentException("Unresolved ingredient");
            }
            slots.add(ingredient.isEmpty() ? null : ingredient);
        }
        return new CraftingScreen.Layout(choice.result(), width, slots);
    }

    private static void appendPlan(List<String> lines, CraftingScreen.Layout layout, CraftPlan<Ingredient> plan, int amount) {
        int perCraft = layout.result().getCount();
        lines.add(tr("每次 ", "Output ") + perCraft + tr(" 个 × ", " × ") + plan.crafts()
                + tr(" 次 = ", plan.crafts() == 1 ? " craft = " : " crafts = ") + plan.produced()
                + (plan.produced() == amount ? "" : tr("，多做 ", ", extra ") + (plan.produced() - amount)));
        if (plan.rows().isEmpty()) {
            lines.add(tr("无序合成，材料位置不限", "Shapeless — any arrangement"));
        } else {
            lines.add(tr("工作台摆法  [-] 留空", "Crafting grid  [-] empty"));
            lines.addAll(plan.rows());
        }
        // Keep even a nine-ingredient recipe within the private chat line limit.
        List<String> materials = new ArrayList<>();
        for (var material : plan.materials()) {
            materials.add(material.symbol() + " " + LocalKnowledge.describeIngredient(material.ingredient(), false)
                    + " ×" + material.required());
        }
        for (int i = 0; i < materials.size(); i += 2) {
            lines.add(String.join("   /   ", materials.subList(i, Math.min(i + 2, materials.size()))));
        }
    }

    LocalAnswer uses(Minecraft game, ClientPacketListener connection, Item input, RecipeQuery query) {
        RecipeManager manager = connection.getRecipeManager();
        // Cache just the last input for paging, never expand every tag into an all-item index.
        if (cachedInput != input || cachedConnection != connection || cachedManager != manager) {
            ItemStack sample;
            try {
                sample = input.getDefaultInstance();
            } catch (RuntimeException e) {
                return LocalAnswer.unavailable(tr("无法读取该物品的默认状态", "Cannot read the default item state."));
            }
            if (sample.isEmpty()) return LocalAnswer.unavailable(tr("该物品为空", "This item is empty."));
            Map<String, Item> unique = new TreeMap<>();
            var registries = game.level.registryAccess();
            for (RecipeHolder<?> holder : manager.getRecipes()) {
                try {
                    Recipe<?> recipe = holder.value();
                    for (Ingredient ingredient : recipe.getIngredients()) {
                        if (!ingredient.isEmpty() && ingredient.test(sample)) {
                            ItemStack result = recipe.getResultItem(registries);
                            if (result != null && !result.isEmpty()) {
                                unique.putIfAbsent(itemId(result.getItem()), result.getItem());
                            }
                            break;
                        }
                    }
                } catch (RuntimeException ignored) {
                    // Some mod recipes cannot be inspected out of their machine context.
                }
            }
            outputs = List.copyOf(unique.values());
            cachedConnection = connection;
            cachedManager = manager;
            cachedInput = input;
        }
        if (outputs.isEmpty()) {
            return LocalAnswer.unavailable(displayName(input) + tr(" 未匹配到已同步配方的材料，按物品默认状态查询。",
                    " matches no synced recipe input in its default state."));
        }
        return usagePage(input, query);
    }

    private LocalAnswer usagePage(Item input, RecipeQuery query) {
        String id = itemId(input);
        String filter = query.namespace();
        boolean byMod = filter.equals("*");
        Map<String, Integer> counts = new TreeMap<>();
        List<Item> matches = new ArrayList<>();
        for (Item output : outputs) {
            String outputId = itemId(output);
            int colon = outputId.indexOf(':');
            if (colon < 1) continue;
            String mod = outputId.substring(0, colon);
            counts.merge(mod, 1, Integer::sum);
            if (filter.isEmpty() || filter.equals(mod)) matches.add(output);
        }
        int total = byMod ? counts.size() : matches.size();
        Link all = new Link(tr("全部", "All"), new RecipeQuery(Kind.USES, id, 1, 1));
        Link mods = new Link(tr("模组", "Mods"), new RecipeQuery(Kind.USES, id, 1, 1, "*"));
        if (total == 0) {
            return new LocalAnswer(List.of(tr("没有匹配的产物，请查看模组列表。", "No matching outputs. See Mods.")),
                    null, List.of(mods, all));
        }
        int pages = Math.ceilDiv(total, PAGE_SIZE);
        if (query.page() > pages) return outOfRange(pages);
        int offset = (query.page() - 1) * PAGE_SIZE;
        int end = Math.min(offset + PAGE_SIZE, total);
        List<String> lines = new ArrayList<>();
        List<Link> links = new ArrayList<>();
        String subject = displayName(input) + (filter.isEmpty() || byMod ? "" : " @" + filter);
        lines.add(subject + tr(" 可用于 ", " → ") + total
                + (byMod ? tr(" 个模组  ·  第 ", " mods  ·  Page ") : tr(" 种产物  ·  第 ", " outputs  ·  Page "))
                + query.page() + "/" + pages + tr(" 页", ""));
        if (byMod) {
            List<String> names = counts.keySet().stream()
                    .sorted(Comparator.<String>comparingInt(counts::get).reversed().thenComparing(Comparator.naturalOrder()))
                    .toList();
            for (String name : names.subList(offset, end)) {
                String label = Integer.toString(links.size() + 1);
                lines.add(label + ". @" + name + "  ·  " + counts.get(name) + tr(" 种产物", " outputs"));
                links.add(new Link(label, new RecipeQuery(Kind.USES, id, 1, 1, name)));
            }
            lines.add(tr("点编号按产物所属模组筛选", "Pick a number to filter by output mod."));
        } else {
            for (Item output : matches.subList(offset, end)) {
                String label = Integer.toString(links.size() + 1);
                String outputId = itemId(output);
                lines.add(label + ". " + displayName(output) + "  (" + outputId + ")");
                links.add(new Link(label, new RecipeQuery(Kind.RECIPE, outputId, 1, 1)));
            }
            lines.add(tr("按默认状态匹配，点编号查产物配方", "Default item state. Pick a number for recipes."));
        }
        links.addAll(navigation(query, id, pages));
        if (RecipeViewer.available()) links.add(new Link("JEI", new RecipeQuery(Kind.JEI_USES, id, 1, 1)));
        if (!byMod && counts.size() > 1) links.add(mods);
        if (!filter.isEmpty()) links.add(all);
        return new LocalAnswer(lines, null, links);
    }

    static List<Link> navigation(RecipeQuery query, String id, int pages) {
        boolean plan = query.kind() != Kind.USES;
        List<Link> links = new ArrayList<>();
        if (query.page() > 1) {
            links.add(new Link(plan ? tr("上一方案", "Prev plan") : tr("上页", "Prev"),
                    new RecipeQuery(query.kind(), id, query.amount(), query.page() - 1, query.namespace())));
        }
        if (query.page() < pages) {
            links.add(new Link(plan ? tr("下一方案", "Next plan") : tr("下页", "Next"),
                    new RecipeQuery(query.kind(), id, query.amount(), query.page() + 1, query.namespace())));
        }
        return links;
    }

    static LocalAnswer outOfRange(int pages) {
        return LocalAnswer.unavailable(tr("序号超出范围，可选 #1 至 #", "Out of range. Choose #1 to #") + pages);
    }
}

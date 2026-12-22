package mcassistant.probe;

import static mcassistant.core.Messages.tr;

import mcassistant.core.local.CraftPlan;
import mcassistant.core.local.StockPlan;
import mcassistant.core.local.LocalAnswer;
import mcassistant.core.local.PrivateRequest;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.local.RecipeQuery.Kind;
import mcassistant.ui.CraftingScreen;
import mcassistant.ui.ProcessScreen;
import mcassistant.ui.RecipeSearchScreen;
import mcassistant.ui.ReportScreen;
import mcassistant.ui.TerminalScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.ArrayList;
import java.util.List;

/** Direct, read-only UI navigation. No generated commands are submitted to the server. */
public final class RecipeDesk {
    private final AssistantRuntime runtime;
    private final LocalKnowledge knowledge;
    private int revision;

    RecipeDesk(AssistantRuntime runtime, LocalKnowledge knowledge) {
        this.runtime = runtime;
        this.knowledge = knowledge;
    }

    void invalidate() { revision++; }

    private void afterChat(Runnable open) {
        var game = Minecraft.getInstance();
        var world = game.level;
        var owner = game.player;
        var before = game.screen;
        int started = ++revision;
        game.tell(() -> {
            if (started == revision && world != null && world == game.level && owner != null && owner == game.player
                    && !owner.isDeadOrDying() && (game.screen == null || game.screen == before && before instanceof ChatScreen))
                open.run();
        });
    }

    void privateRequest(String raw) {
        var which = PrivateRequest.parse(raw);
        afterChat(() -> TerminalScreen.launch(runtime, which, null));
    }

    void browseAfterChat(boolean uses) {
        afterChat(() -> {
            var held = Minecraft.getInstance().player.getMainHandItem();
            if (uses && !held.isEmpty()) uses(held, null);
            else browse(null, null);
        });
    }

    void present(RecipeQuery query) {
        afterChat(() -> open(query, null, 95));
    }

    public void browse(String draft, Screen parent) {
        runtime.searchFlow().invalidate();
        Minecraft.getInstance().setScreen(new RecipeSearchScreen(draft, knowledge::findItems, knowledge::processes, this, parent));
    }

    public void plans(Screen parent) { TerminalScreen.launch(runtime, PrivateRequest.PLANS, parent); }

    public void remember(RecipeQuery query, int confidence) { runtime.session().remember(query, confidence); }

    public RecipeQuery query(ItemStack result, Kind kind, int amount, int page) {
        return new RecipeQuery(kind, LocalKnowledge.itemId(result.getItem()), amount, page);
    }

    public void uses(ItemStack result, Screen parent) { open(query(result, Kind.USES, 1, 1), parent, 95); }

    public static Item item(String target) {
        ResourceLocation id = ResourceLocation.tryParse(target);
        return id == null || !BuiltInRegistries.ITEM.containsKey(id) ? Items.AIR : BuiltInRegistries.ITEM.get(id);
    }

    public static String name(String target) {
        Item value = item(target);
        return value == Items.AIR ? target : LocalKnowledge.displayName(value);
    }

    public static ItemStack icon(String target) {
        try { return item(target).getDefaultInstance(); }
        catch (RuntimeException | LinkageError ignored) { return ItemStack.EMPTY; }
    }

    private LocalAnswer lookup(RecipeQuery query) {
        if (query.error() != null) return LocalAnswer.unavailable(query.error());
        Item value = item(query.target());
        if (value != Items.AIR) {
            try { return knowledge.lookup(value, query); }
            catch (RuntimeException | LinkageError ignored) { /* An optional mod or recipe may no longer be loaded. */ }
        }
        return LocalAnswer.unavailable(tr("当前物品或配方不可读，请重新搜索。", "This item or recipe is unavailable. Search again."));
    }

    public void open(RecipeQuery query, Screen parent, int confidence) {
        var game = Minecraft.getInstance();
        if (game.player == null || game.level == null) return;
        runtime.searchFlow().invalidate();
        if (query.kind() == Kind.JEI || query.kind() == Kind.JEI_USES) {
            RecipeViewer.open(icon(query.target()), query.kind() == Kind.JEI_USES);
            return;
        }
        // UI-originated changes use the live layout. Avoid a second scan of pack data for a textual preview.
        if (query.error() == null && layout(query, parent, confidence)) return;
        showText(query, lookup(query), parent, confidence);
    }

    private void showText(RecipeQuery query, LocalAnswer answer, Screen parent, int confidence) {
        if (answer.isAvailable() && (query.kind() == Kind.COMPARE || query.kind() == Kind.CAPACITY
                || query.kind() == Kind.MACHINE_CAPACITY)) remember(query, confidence);
        Minecraft.getInstance().setScreen(new ReportScreen(this, parent, query, answer));
    }

    private boolean layout(RecipeQuery query, Screen parent, int confidence) {
        Kind kind = query.kind();
        if (kind != Kind.VIEW && kind != Kind.STOCK && kind != Kind.PLAN && kind != Kind.PROCESS
                && kind != Kind.SUPPLY) return false;
        Item target = item(query.target());
        if (target == Items.AIR) return false;
        int page = query.page();
        try {
            if (kind == Kind.STOCK || kind == Kind.PLAN || kind == Kind.VIEW) {
                var choices = knowledge.crafts(target);
                if (choices.size() >= page) {
                    var layout = choices.at().apply(page);
                    Minecraft.getInstance().setScreen(new CraftingScreen(layout, query.amount(), page, choices,
                            knowledge::crafts, this, parent, kind == Kind.STOCK));
                    return true;
                }
                if (choices.size() > 0) return false;
                kind = kind == Kind.STOCK ? Kind.SUPPLY : Kind.PROCESS;
            }
            var machines = knowledge.processes(target);
            if (machines == null || machines.size() < page) return false;
            var process = new RecipeQuery(kind, query.target(), query.amount(), page);
            Minecraft.getInstance().setScreen(new ProcessScreen(parent, target.getDefaultInstance(), machines,
                    count -> open(new RecipeQuery(Kind.VIEW, query.target(), count, 1), parent, 95),
                    this, process, confidence));
            return true;
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    /** Export the figures the player actually saw, even if the inventory has since changed. */
    public void sendStock(RecipeQuery query, CraftPlan<Ingredient> plan, StockPlan stock, String scope) {
        var lines = new ArrayList<String>();
        lines.add(name(query.target()) + " ×" + query.amount() + tr("  ·  方案 #", "  ·  Plan #") + query.page());
        RecipeGuide.appendStock(lines, plan, stock, scope);
        print(new LocalAnswer(lines, null, List.of(
                new RecipeQuery.Link(tr("重算", "Recheck"), query),
                new RecipeQuery.Link(tr("看图", "View"),
                        new RecipeQuery(Kind.VIEW, query.target(), query.amount(), query.page())),
                new RecipeQuery.Link(tr("查用途", "Uses"), new RecipeQuery(Kind.USES, query.target(), 1, 1)),
                new RecipeQuery.Link(tr("能做多少", "Capacity"), new RecipeQuery(Kind.CAPACITY, query.target(), 1, query.page())))));
    }

    public void send(RecipeQuery query) {
        if (query.kind() == Kind.VIEW)
            query = new RecipeQuery(Kind.PLAN, query.target(), query.amount(), query.page());
        print(lookup(query));
    }

    public void print(LocalAnswer answer) {
        runtime.engine().printPrivate(answer);
        Minecraft.getInstance().setScreen(null);
    }
}

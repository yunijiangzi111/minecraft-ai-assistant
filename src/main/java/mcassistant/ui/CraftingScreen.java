package mcassistant.ui;

import static mcassistant.ui.UiText.tr;

import mcassistant.core.local.CraftPlan;
import mcassistant.core.local.StockPlan;
import mcassistant.probe.InventoryCheck;
import mcassistant.core.local.RecipeQuery;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.List;
import java.util.function.Function;
import java.util.function.IntFunction;

/** Read-only reference. The inventory comparison is opt-in and scoped to this screen. */
public final class CraftingScreen extends GuidePanel {
    public record Plans(int size, IntFunction<Layout> at) {}

    public record Layout(ItemStack result, int width, List<Ingredient> slots) {
        public CraftPlan<Ingredient> calculate(int amount) {
            return CraftPlan.calculate(amount, result.getCount(), width, slots);
        }
    }

    private final Plans plans;
    private final Function<Item, Plans> lookup;
    private final CraftingScreen parent;
    private final int depth;
    private final RecipeSearchScreen browser;
    private int amount, page, first;
    private Layout layout;
    private CraftPlan<Ingredient> plan;
    private final int[] options = new int[9];
    private int errorTicks;
    private StockPlan stock;
    private int refreshTicks;
    private String notice = "";

    public CraftingScreen(Layout layout, int amount, int page, Plans plans, Function<Item, Plans> lookup) {
        this(layout, amount, page, plans, lookup, null);
    }

    private CraftingScreen(Layout layout, int amount, int page, Plans plans, Function<Item, Plans> lookup,
                           CraftingScreen parent) {
        super(Component.literal(tr("合成图解", "Crafting guide")));
        this.layout = layout;
        this.amount = amount;
        this.page = page;
        this.plans = plans;
        this.lookup = lookup;
        this.parent = parent;
        this.depth = parent == null ? 0 : parent.depth + 1;
        this.browser = parent != null ? parent.browser
                : net.minecraft.client.Minecraft.getInstance().screen instanceof RecipeSearchScreen search ? search : null;
        this.plan = layout.calculate(amount);
    }

    @Override
    protected void init() {
        super.init();
        if (parent != null) {
            control(13, 12, "<", tr("返回上一级", "Back to previous recipe"), () -> minecraft.setScreen(parent));
        }
        control(277, 12, "×", tr("关闭", "Close"), this::onClose);
        if (plans.size() > 1) {
            control(195, 12, "<", tr("上一方案", "Previous plan"), () -> switchTo(page - 1)).active = page > 1;
            control(252, 12, ">", tr("下一方案", "Next plan"), () -> switchTo(page + 1)).active = page < plans.size();
        }
        if (plan.materials().size() > PER_PAGE) {
            control(277, 46, first == 0 ? ">" : "<", tr("切换材料页", "More materials"), () -> {
                first = first == 0 ? PER_PAGE : 0;
                rebuildWidgets();
            });
        }
        control(185, 46, 59, stock == null ? tr("查缺料", "Missing") : tr("看用量", "Totals"),
                tr("仅本机核对主背包与快捷栏，替代品合并计算，不计容器返还",
                        "Check inventory and hotbar privately. Alternatives count together. No returns."), () -> {
                    if (stock == null) refreshStock();
                    else stock = null;
                    rebuildWidgets();
                });
        control(57, 190, "-", tr("减少 1，按住 Shift 减少 64", "Subtract 1, hold Shift for 64"), () -> adjust(-1));
        control(118, 190, "+", tr("增加 1，按住 Shift 增加 64", "Add 1, hold Shift for 64"), () -> adjust(1));
    }

    private void refreshStock() {
        try {
            stock = InventoryCheck.read(plan);
            refreshTicks = 10;
        } catch (RuntimeException unreadable) {
            stock = null;
            warn(tr("无法核对背包", "Inventory unavailable"));
        }
    }

    private void adjust(int direction) {
        amount = Math.clamp(amount + direction * (hasShiftDown() ? 64 : 1), 1, RecipeQuery.MAX_AMOUNT);
        plan = layout.calculate(amount);
        errorTicks = 0;
        if (stock != null) refreshStock();
    }

    private void switchTo(int next) {
        if (next < 1 || next > plans.size()) return;
        try {
            Layout candidate = plans.at().apply(next);
            plan = candidate.calculate(amount);
            layout = candidate;
        } catch (RuntimeException unreadable) {
            warn(tr("该方案无法换算", "Unsupported plan"));
            return;
        }
        page = next;
        first = errorTicks = 0;
        if (stock != null) refreshStock();
        java.util.Arrays.fill(options, 0);
        rebuildWidgets();
    }

    private void warn(String message) {
        notice = message;
        errorTicks = 60;
    }

    private void inspect(int group) {
        int needed = plan.materials().get(group).required();
        if (depth >= 12 || needed > RecipeQuery.MAX_AMOUNT) {
            warn(tr("请单独查询该材料", "Look up separately"));
            return;
        }
        Plans children = lookup.apply(option(group).getItem());
        for (int i = 1; i <= children.size(); i++) {
            CraftingScreen child;
            try {
                child = new CraftingScreen(children.at().apply(i), needed, i, children, lookup, this);
            } catch (RuntimeException unsupported) {
                continue;
            }
            minecraft.setScreen(child);
            return;
        }
        warn(tr("没有可用的工作台配方", "No crafting recipe"));
    }

    @Override
    public void onClose() {
        if (browser != null && minecraft.level != null && minecraft.player != null) minecraft.setScreen(browser);
        else super.onClose();
    }

    @Override
    public void tick() {
        if (errorTicks > 0) errorTicks--;
        if (minecraft.level == null || minecraft.player == null) onClose();
        else if (stock != null && --refreshTicks <= 0) {
            refreshStock();
            if (stock == null) rebuildWidgets();
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.renderBackground(g, mouseX, mouseY, delta);
        rect(g, 12, 42, W - 24, 1, EDGE);
        rect(g, 113, 52, 1, 119, EDGE);
        rect(g, 12, 180, W - 24, 1, EDGE);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        ItemStack hovered = ItemStack.EMPTY;
        int highlight = -1;
        int x = mouseX - left, y = mouseY - top;
        ItemStack result = layout.result();
        int start = parent == null ? 13 : 38;
        rect(g, start, 10, 24, 24, 0xff465351);
        g.renderOutline(left + start, top + 10, 24, 24, GOLD);
        g.renderItem(result, left + start + 4, top + 14);
        if (inside(x, y, start, 10, 24, 24)) hovered = result;
        text(g, fit(result.getHoverName().getString(), (plans.size() > 1 ? 155 : 236) - start), start + 32, 11, PAPER);
        text(g, tr("每次产出 ", "Per craft  ") + result.getCount() + tr("  /  仅本机", "  /  Local"), start + 32, 25, MUTED);
        if (plans.size() > 1) centered(g, page + "/" + plans.size(), 233, 18, GOLD);
        text(g, layout.width() == 0 ? tr("无序合成", "Shapeless") : tr("工作台摆法", "Crafting grid"), 14, 51, MINT);
        text(g, stock == null ? tr("材料清单", "Materials") : tr("背包缺口", "Shortfall"), 126, 51, MINT);
        if (plan.materials().size() > PER_PAGE) {
            text(g, first == 0 ? "1/2" : "2/2", 250, 51, MUTED);
        }
        int index = rowAt(x, y);
        if (index >= 0) highlight = index;
        int overGrid = gridAt(x, y);
        if (overGrid >= 0) highlight = overGrid;
        for (int i = 0; i < 9; i++) {
            int group = groupAt(i);
            int sx = 14 + i % 3 * 29, sy = 69 + i / 3 * 29;
            boolean selected = group >= 0 && group == highlight;
            rect(g, sx, sy, 27, 27, selected ? 0xff436d62 : group < 0 ? 0xff0f1e24 : 0xff3a4d52);
            g.renderOutline(left + sx, top + sy, 27, 27, selected ? MINT : EDGE);
            if (group >= 0) {
                ItemStack icon = option(group);
                g.renderItem(icon, left + sx + 6, top + sy + 6);
                if (inside(x, y, sx, sy, 27, 27)) hovered = icon;
            }
        }
        centered(g, tr("合成 ", "Crafts  ") + plan.crafts() + tr(" 次", ""), 56, 162, GOLD);
        for (int k = first; k < Math.min(plan.materials().size(), first + PER_PAGE); k++) {
            var material = plan.materials().get(k);
            int sy = 66 + 22 * (k - first);
            ItemStack icon = option(k);
            rect(g, 123, sy, 172, 21, highlight == k ? 0xff30594f : 0xff22373c);
            rect(g, 125, sy + 1, 19, 19, 0xff3a4d52);
            g.renderItem(icon, left + 126, top + sy + 2);
            int count = material.ingredient().getItems().length;
            int missing = stock == null ? -1 : stock.missing().get(k);
            String qty = stock == null ? "×" + material.required()
                    : missing == 0 ? tr("已齐", "Ready") : tr("缺 ", "−") + missing;
            int end = 290 - font.width(qty);
            String suffix = count > 1 ? (stock == null ? "  " + (options[k] + 1) + "/" + count
                    : tr(" 等" + count + "种", " +" + (count - 1))) : "";
            if (end - 153 - font.width(suffix) < 30) suffix = "";
            String name = fit(icon.getHoverName().getString(), end - 153 - font.width(suffix));
            text(g, name, 148, sy + 6, PAPER);
            text(g, suffix, 148 + font.width(name), sy + 6, MINT);
            text(g, qty, end, sy + 6, missing == 0 ? MINT : missing > 0 ? 0xffffad8a : GOLD);
            if (stock != null) {
                int filled = (material.required() - missing) * 141 / material.required();
                rect(g, 148, sy + 18, 141, 1, EDGE);
                if (filled > 0) rect(g, 148, sy + 18, filled, 1, MINT);
            }
            if (stock != null && index == k && x >= 146) {
                int have = material.required() - missing;
                setTooltipForNextRenderPass(Component.literal(icon.getHoverName().getString()
                        + tr("  ·  已分配 ", "  ·  Allocated ") + have + "/" + material.required()
                        + (count > 1 ? tr("（含替代品）", " (incl. alternatives)") : "")));
            } else if (index == k && (x < 146 || name.endsWith("…"))) hovered = icon;
        }
        if (plan.materials().size() - first < PER_PAGE) {
            boolean optionsAvailable = plan.materials().stream().anyMatch(m -> m.ingredient().getItems().length > 1);
            String tip = optionsAvailable ? tr("点格子查配方，点清单换材料", "Grid: recipe  /  Row: swap")
                    : tr("点击格子查看材料配方", "Click grid to inspect an item");
            text(g, stock == null ? tip : tr("已合计可替换的材料", "Includes alternatives"), 126, 163, MUTED);
        }
        text(g, tr("目标", "Target"), 14, 195, MUTED);
        centered(g, Integer.toString(amount), 97, 195, PAPER);
        String total = tr("产出 ", "Total ") + plan.produced();
        if (plan.produced() > amount) total += tr("   多做 ", "   Extra ") + (plan.produced() - amount);
        if (stock != null) total = tr("背包可做 ", "Ready ") + stock.readyCrafts() + "/" + plan.crafts() + tr(" 次", " crafts");
        if (errorTicks > 0) total = notice;
        text(g, total, 294 - font.width(total), 195, errorTicks > 0 ? GOLD : MINT);
        if (!hovered.isEmpty()) g.renderTooltip(font, hovered, mouseX, mouseY);
    }

    private int rowAt(int x, int y) {
        int index = first + (y - 66) / 22;
        return inside(x, y, 123, 66, 172, 22 * PER_PAGE) && index < plan.materials().size() ? index : -1;
    }

    private int gridAt(int x, int y) {
        if (!inside(x, y, 14, 69, 87, 87) || (x - 14) % 29 >= 27 || (y - 69) % 29 >= 27) return -1;
        return groupAt((y - 69) / 29 * 3 + (x - 14) / 29);
    }

    private int groupAt(int cell) {
        int columns = layout.width() == 0 ? 3 : layout.width();
        int col = cell % 3 - (3 - columns) / 2;
        int slot = cell / 3 * columns + col;
        if (col < 0 || col >= columns || slot >= layout.slots().size()) return -1;
        Ingredient ingredient = layout.slots().get(slot);
        if (ingredient == null) return -1;
        for (int i = 0; i < plan.materials().size(); i++) {
            if (plan.materials().get(i).ingredient().equals(ingredient)) return i;
        }
        return -1;
    }

    private ItemStack option(int index) {
        return plan.materials().get(index).ingredient().getItems()[options[index]];
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x = (int) mouseX - left, y = (int) mouseY - top;
        int group = gridAt(x, y);
        if (group >= 0 && button == 0) {
            inspect(group);
            return true;
        }
        int index = rowAt(x, y);
        if (index >= 0 && (button == 0 || button == 1)) {
            int count = plan.materials().get(index).ingredient().getItems().length;
            options[index] = Math.floorMod(options[index] + (button == 0 ? 1 : -1), count);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

}

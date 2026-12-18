package mcassistant.ui;

import static mcassistant.ui.UiText.tr;

import mcassistant.core.ChatText;
import mcassistant.core.local.RecipeQuery;
import mcassistant.probe.RecipeViewer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import java.util.LinkedHashMap;
import java.util.function.IntFunction;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.IntConsumer;

/** A quantity calculator for the active world's Create processing recipes. */
public final class ProcessScreen extends GuidePanel {
    public record Grid(int width, int height, List<Ingredient> slots, int yield) {}
    public record Plans(int size, boolean hasCrafting, BiFunction<Integer, Integer, List<String>> describe,
                        IntFunction<Grid> grid) {}
    private record Row(FormattedCharSequence text, int group, boolean first) {}

    private static final int VISIBLE = 6;
    private final RecipeSearchScreen browser;
    private final ItemStack item;
    private final Plans plans;
    private final IntConsumer crafting;
    private final List<Row> rows = new ArrayList<>();
    private String machine, source;
    private Grid grid;
    private final List<Ingredient> parts = new ArrayList<>();
    private int amount = 1, page = 1, offset;

    public ProcessScreen(RecipeSearchScreen browser, ItemStack item, Plans plans, IntConsumer crafting) {
        super(Component.literal(tr("加工工序", "Processing")));
        this.browser = browser;
        this.item = item;
        this.plans = plans;
        this.crafting = crafting;
    }

    @Override
    protected void init() {
        super.init();
        List<String> lines = plans.describe().apply(amount, page);
        machine = ChatText.flatten(lines.get(1));
        source = ChatText.flatten(lines.getLast());
        rows.clear();
        grid = lines.size() > 3 ? plans.grid().apply(page) : null;
        parts.clear();
        if (grid != null) {
            int batches = Math.ceilDiv(amount, grid.yield());
            var needs = new LinkedHashMap<Ingredient, Integer>();
            for (var slot : grid.slots()) if (!slot.isEmpty()) needs.merge(slot, batches, Integer::sum);
            needs.forEach((part, count) -> {
                String qty = " ×" + count;
                var items = part.getItems();
                String alternatives = items.length == 1 ? "" : tr(" 等" + items.length + "种", " +" + (items.length - 1));
                String label = fit(items[0].getHoverName().getString(), 135 - font.width(qty + alternatives));
                rows.add(new Row(Component.literal(label + alternatives + qty).getVisualOrderText(), parts.size(), true));
                parts.add(part);
            });
        } else for (int i = 2; i < lines.size() - 1; i++) {
            boolean first = true;
            for (var text : font.split(Component.literal(ChatText.flatten(lines.get(i))), 248)) {
                rows.add(new Row(text, i - 2, first));
                first = false;
            }
        }
        if (rows.isEmpty()) {
            rows.add(new Row(Component.literal(tr("请在原配方中核对特殊材料。", "Check the original recipe."))
                    .getVisualOrderText(), 0, true));
        }
        offset = Math.clamp(offset, 0, Math.max(0, rows.size() - VISIBLE));
        control(13, 12, "<", tr("返回搜索结果", "Back to results"), this::onClose);
        control(277, 12, "×", tr("返回聊天", "Return to chat"), browser::onClose);
        if (plans.size() > 1) {
            control(195, 12, "<", tr("上一工序方案", "Previous process"), () -> change(-1)).active = page > 1;
            control(252, 12, ">", tr("下一工序方案", "Next process"), () -> change(1)).active = page < plans.size();
        }
        control(57, 190, "-", tr("减少 1，按住 Shift 减少 64", "Subtract 1, hold Shift for 64"), () -> adjust(-1));
        control(118, 190, "+", tr("增加 1，按住 Shift 增加 64", "Add 1, hold Shift for 64"), () -> adjust(1));
        if (RecipeViewer.available()) {
            control(256, 190, 40, "JEI", tr("在 JEI 中查看物品配方", "View item recipes in JEI"),
                    () -> RecipeViewer.open(item, false));
        }
        if (plans.hasCrafting()) {
            control(180, 190, 70, tr("工作台", "Crafting"), tr("按此目标查看工作台配方", "Crafting grid for this amount"),
                    () -> crafting.accept(amount));
        }
        if (rows.size() > VISIBLE) {
            control(275, 160, offset + VISIBLE < rows.size() ? ">" : "<",
                    tr("滚轮浏览，点击翻页", "Scroll or click to page"), () -> {
                        offset = offset + VISIBLE < rows.size() ? offset + VISIBLE : 0;
                        rebuildWidgets();
                    });
        }
    }

    private void change(int direction) {
        page = Math.clamp(page + direction, 1, plans.size());
        offset = 0;
        rebuildWidgets();
    }

    private void adjust(int direction) {
        amount = Math.clamp(amount + direction * (hasShiftDown() ? 64 : 1), 1, RecipeQuery.MAX_AMOUNT);
        rebuildWidgets();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0 || rows.size() <= VISIBLE || !inside((int) x - left, (int) y - top, 12, 45, 284, 132))
            return false;
        offset += vertical > 0 ? -1 : 1;
        rebuildWidgets();
        return true;
    }

    @Override
    public void onClose() {
        if (minecraft.level != null && minecraft.player != null) minecraft.setScreen(browser);
        else super.onClose();
    }

    @Override
    public void tick() {
        if (minecraft.level == null || minecraft.player == null) super.onClose();
    }

    private void renderGrid(GuiGraphics g, int mx, int my) {
        int size = Math.min(23, 108 / Math.max(grid.width(), grid.height()));
        int x0 = 68 - size * grid.width() / 2;
        int y0 = 103 - size * grid.height() / 2;
        for (int i = 0; i < grid.slots().size(); i++) {
            int x = x0 + i % grid.width() * size, y = y0 + i / grid.width() * size;
            var slot = grid.slots().get(i);
            boolean hover = inside(mx, my, x, y, size, size);
            rect(g, x, y, size - 1, size - 1, slot.isEmpty() ? 0xff0e2024 : hover ? 0xff467869 : 0xff365057);
            if (!slot.isEmpty()) {
                var stack = slot.getItems()[0];
                int pad = (size - 16) / 2;
                g.renderItem(stack, left + x + pad, top + y + pad);
                if (hover) setTooltipForNextRenderPass(stack.getHoverName());
            }
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        super.renderBackground(g, mx, my, delta);
        rect(g, 39, 10, 24, 24, 0xff465351);
        g.renderOutline(left + 39, top + 10, 24, 24, GOLD);
        g.renderItem(item, left + 43, top + 14);
        int limit = plans.size() > 1 ? 119 : 200;
        String name = item.getHoverName().getString();
        text(g, fit(name, limit), 70, 11, PAPER);
        text(g, fit(machine, limit), 70, 25, MINT);
        if (plans.size() > 1) centered(g, page + "/" + plans.size(), 233, 18, GOLD);
        if (inside(mx - left, my - top, 39, 10, limit + 31, 24)) {
            setTooltipForNextRenderPass(Component.literal(name + "\n" + machine));
        }
        rect(g, 12, 42, W - 24, 1, EDGE);
        rect(g, 12, 182, W - 24, 1, EDGE);
        if (grid != null) renderGrid(g, mx - left, my - top);
        for (int i = 0; i < VISIBLE && offset + i < rows.size(); i++) {
            var row = rows.get(i + offset);
            int y = 49 + i * 18;
            if (grid != null) {
                var ingredient = parts.get(row.group());
                var stack = ingredient.getItems()[0];
                rect(g, 128, y, 167, 17, 0xff20353a);
                g.renderItem(stack, left + 131, top + y);
                g.drawString(font, row.text(), left + 151, top + y + 4, PAPER, false);
                if (inside(mx - left, my - top, 128, y, 167, 17)) setTooltipForNextRenderPass(stack.getHoverName());
                continue;
            }
            boolean summary = row.group() == 0;
            int accent = summary ? GOLD : MINT;
            rect(g, 13, y, 282, 17, summary ? 0xff3c4036 : 0xff20353a);
            rect(g, 23, y, 1, 18, EDGE);
            if (row.first()) {
                rect(g, 21, y + 6, 5, 5, accent);
                rect(g, 22, y + 7, 3, 3, INK);
            }
            g.drawString(font, row.text(), left + 35, top + y + 4, summary ? GOLD : PAPER, false);
        }
        text(g, fit(source, rows.size() > VISIBLE ? 253 : 281), 14, 166, MUTED);
        if (inside(mx - left, my - top, 13, 161, 255, 16)) setTooltipForNextRenderPass(Component.literal(source));
        text(g, tr("目标", "Target"), 14, 195, MUTED);
        centered(g, Integer.toString(amount), 97, 195, PAPER);
    }
}

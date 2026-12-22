package mcassistant.ui;

import static mcassistant.ui.UiText.tr;

import mcassistant.core.ChatText;
import mcassistant.probe.RecipeViewer;
import mcassistant.probe.RecipeDesk;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.local.LocalAnswer;
import net.minecraft.client.gui.screens.Screen;
import mcassistant.probe.SupplySheet;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** A quantity calculator for the active world's Create processing recipes. */
public final class ProcessScreen extends QuantityPanel {
    public record Grid(int width, int height, List<Ingredient> slots, int yield) {}
    @FunctionalInterface
    public interface Supplies {
        SupplySheet read(int amount, int page, int confidence);
    }
    public record Plans(int size, boolean hasCrafting, BiFunction<Integer, Integer, List<String>> describe,
                        Supplies supplies, IntFunction<Grid> grid) {}
    private record Row(FormattedCharSequence text, int group, boolean first) {}

    private static final int VISIBLE = 6;
    private final Screen browser;
    private final RecipeDesk desk;
    private final ItemStack item;
    private final Plans plans;
    private final IntConsumer crafting;
    private final List<Row> rows = new ArrayList<>();
    private String machine, source;
    private Grid grid;
    private final List<Ingredient> parts = new ArrayList<>();
    private int amount = 1, page = 1, offset, confidence = 95;
    private boolean checking;
    private SupplySheet sheet;

    public ProcessScreen(Screen browser, ItemStack item, Plans plans, IntConsumer crafting,
                         RecipeDesk desk, RecipeQuery query, int confidence) {
        super(Component.literal(tr("加工工序", "Processing")));
        this.browser = browser;
        this.item = item;
        this.plans = plans;
        this.crafting = crafting;
        this.desk = desk;
        this.page = query.page();
        this.amount = query.amount();
        this.confidence = confidence;
        this.checking = query.kind() == RecipeQuery.Kind.SUPPLY;
    }

    @Override
    protected void init() {
        super.init();
        rows.clear();
        parts.clear();
        if (checking) initSupplies();
        else initProcess();
        offset = Math.clamp(offset, 0, Math.max(0, rows.size() - visible()));
        controls();
    }

    private int visible() {
        return checking ? VISIBLE - 1 : VISIBLE;
    }

    private void initSupplies() {
        grid = null;
        if (sheet == null) sheet = plans.supplies().read(amount, page, confidence);
        machine = tr("备料  ·  ", "Supplies  ·  ") + sheet.machine();
        source = sheet.scope();
        if (!sheet.coverage().isBlank()) source = sheet.coverage() + (source.isBlank() ? "" : " · " + source);
        if (RecipeViewer.available() && !sheet.parts().isEmpty())
            source += tr("  ·  点图标查 JEI", "  ·  Icons: JEI");
        for (int i = 0; i < sheet.parts().size(); i++) {
            var part = sheet.parts().get(i);
            rows.add(new Row(Component.literal(part.label()).getVisualOrderText(), i, true));
        }
        for (String extra : sheet.separate()) {
            for (var line : font.split(Component.literal(ChatText.flatten(extra)), 251)) {
                rows.add(new Row(line, -1, true));
            }
        }
        if (sheet.probabilistic()) {
            control(247, 48, 48, "≥" + confidence + "%", tr("切换目标达标概率：90%、95%、99%。按每次独立估算，不保底。",
                    "Target chance: 90%, 95%, 99%. Independent rolls, no guarantee."), () -> {
                confidence = confidence == 95 ? 99 : confidence == 99 ? 90 : 95;
                refresh();
            });
        }
    }

    private void initProcess() {
        List<String> lines = plans.describe().apply(amount, page);
        machine = ChatText.flatten(lines.get(1));
        source = ChatText.flatten(lines.getLast());
        grid = lines.size() > 3 ? plans.grid().apply(page) : null;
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
    }

    private void controls() {
        control(13, 12, "<", tr("返回搜索结果", "Back to results"), this::onClose);
        control(277, 12, "×", tr("关闭", "Close"), () -> minecraft.setScreen(null));
        var here = desk.query(item, checking ? RecipeQuery.Kind.SUPPLY : RecipeQuery.Kind.PROCESS, amount, page);
        desk.remember(here, confidence);
        actions(() -> desk.plans(this), () -> desk.uses(item, this), () -> {
            if (checking) {
                var lines = new ArrayList<String>();
                lines.add(item.getHoverName().getString() + " ×" + amount + "  ·  #" + page);
                lines.addAll(sheet.lines(confidence));
                desk.print(LocalAnswer.of(lines));
            } else desk.send(here);
        });
        if (plans.size() > 1) {
            control(195, 12, "<", tr("上一工序方案", "Previous process"), () -> change(-1)).active = page > 1;
            control(252, 12, ">", tr("下一工序方案", "Next process"), () -> change(1)).active = page < plans.size();
        }
        quantity(() -> amount, this::setAmount);
        if (RecipeViewer.available()) {
            control(256, 190, 40, "JEI", tr("在 JEI 中查看物品配方", "View item recipes in JEI"),
                    () -> RecipeViewer.open(item, false));
        }
        control(143, 190, 54, checking ? tr("工序", "Process") : tr("备料", "Supplies"),
                checking ? tr("返回工序步骤", "Back to steps")
                        : tr("本机核对背包，概率产物按达标率估算", "Check inventory locally and plan chance outputs"),
                () -> {
                    checking = !checking;
                    refresh();
                });
        if (checking) {
            control(201, 190, 51, tr("重算", "Refresh"), tr("按当前背包重新核对", "Recheck current inventory"), this::refresh);
        } else if (plans.hasCrafting()) {
            control(201, 190, 51, tr("工作台", "Craft"), tr("按此目标查看工作台配方", "Crafting grid for this amount"),
                    () -> crafting.accept(amount));
        }
        if (rows.size() > visible()) {
            control(275, 160, offset + visible() < rows.size() ? ">" : "<",
                    tr("滚轮浏览，点击翻页", "Scroll or click to page"), () -> {
                        offset = offset + visible() < rows.size() ? offset + visible() : 0;
                        rebuildWidgets();
                    });
        }
    }

    private void change(int direction) {
        page = Math.clamp(page + direction, 1, plans.size());
        refresh();
    }

    private void refresh() {
        sheet = null;
        offset = 0;
        rebuildWidgets();
    }

    private void setAmount(int target) {
        amount = target;
        refresh();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0 || rows.size() <= visible() || !inside((int) x - left, (int) y - top, 12, 45, 284, 132))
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

    @Override
    protected boolean click(double x, double y, int button) {
        if (button == 0 && checking && RecipeViewer.available()) {
            int mx = (int) x - left, my = (int) y - top;
            for (int i = 0; i < visible() && offset + i < rows.size(); i++) {
                int index = rows.get(offset + i).group();
                if (index >= 0 && inside(mx, my, 13, 70 + i * 18, 23, 17)) {
                    var input = sheet.parts().get(index).ingredient().getItems()[0];
                    RecipeViewer.open(input, hasShiftDown());
                    return true;
                }
            }
        }
        return super.click(x, y, button);
    }

    private void renderSupplies(GuiGraphics g, int mx, int my) {
        int width = sheet.probabilistic() ? 229 : 282;
        rect(g, 13, 48, width, 19, 0xff3c4036);
        text(g, fit(sheet.summary(), width - 12), 19, 53, GOLD);
        if (inside(mx, my, 13, 48, width, 19)) setTooltipForNextRenderPass(Component.literal(sheet.summary()));
        for (int i = 0; i < visible() && offset + i < rows.size(); i++) {
            var row = rows.get(offset + i);
            int y = 70 + i * 18;
            rect(g, 13, y, 282, 17, 0xff20353a);
            if (row.group() < 0) {
                g.drawString(font, row.text(), left + 19, top + y + 4, GOLD, false);
                continue;
            }
            var part = sheet.parts().get(row.group());
            int color = part.missing() == 0 ? MINT : 0xffffac89;
            var stack = part.ingredient().getItems()[0];
            boolean icon = inside(mx, my, 13, y, 23, 17);
            if (icon && RecipeViewer.available()) rect(g, 13, y, 23, 17, 0xff467869);
            g.renderItem(stack, left + 17, top + y);
            int statusX = 289 - font.width(part.status());
            int amountX = Math.min(218, statusX - 9) - font.width(part.allocated());
            String label = part.label();
            text(g, fit(label, amountX - 45), 38, y + 4, PAPER);
            text(g, part.allocated(), amountX, y + 4, MUTED);
            text(g, part.status(), statusX, y + 4, color);
            int bar = (int) (147L * (part.required() - part.missing()) / part.required());
            rect(g, 38, y + 15, 147, 1, EDGE);
            rect(g, 38, y + 15, bar, 1, MINT);
            if (icon || (font.width(label) > amountX - 45 && inside(mx, my, 38, y, amountX - 45, 17))) {
                String hint = icon && RecipeViewer.available() ? tr("\n点击查图示物品配方，Shift 点击查用途",
                        "\nClick for displayed item recipes, Shift-click for uses") : "";
                setTooltipForNextRenderPass(Component.literal(label + "\n" + part.allocated() + "  ·  " + part.status() + hint));
            }
        }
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
        if (checking) renderSupplies(g, mx - left, my - top);
        if (grid != null) renderGrid(g, mx - left, my - top);
        for (int i = 0; !checking && i < VISIBLE && offset + i < rows.size(); i++) {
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
        int available = rows.size() > visible() ? 253 : 281;
        if (checking && !sheet.coverage().isBlank()) {
            String runs = tr("可做 ", "Runs ") + sheet.ready() + "/" + sheet.batches();
            int rest = 14 + font.width(runs) + 8;
            text(g, runs, 14, 166, sheet.ready() >= sheet.batches() ? MINT : GOLD);
            text(g, fit(sheet.scope(), available - rest + 14), rest, 166, MUTED);
        } else text(g, fit(source, available), 14, 166, MUTED);
        if (!source.isEmpty() && inside(mx - left, my - top, 13, 161, 255, 16)) {
            setTooltipForNextRenderPass(Component.literal(checking ? source + tr("\n已分配 / 所需。另备流体与工具。",
                    "\nUsed / needed. Fluids and tools are separate.") : source));
        }
        text(g, tr("目标", "Target"), 14, 195, MUTED);
    }
}

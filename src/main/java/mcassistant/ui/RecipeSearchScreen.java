package mcassistant.ui;

import static mcassistant.ui.UiText.tr;

import mcassistant.core.local.ItemCatalog.Entry;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Search stays in memory. Only a selected registry ID is submitted to the private lookup path. */
public final class RecipeSearchScreen extends GuidePanel {
    private final String draft;
    private final Function<String, List<Entry>> find;
    private final Consumer<String> submit;
    private final AbstractButton[] views = new AbstractButton[PER_PAGE], uses = new AbstractButton[PER_PAGE];
    private final ItemStack[] icons = new ItemStack[PER_PAGE];
    private AbstractButton previous, next;
    private EditBox input;
    private List<Entry> items = List.of();
    private int page;

    public RecipeSearchScreen(String draft, Function<String, List<Entry>> find, Consumer<String> submit) {
        super(Component.literal(tr("本地配方", "Local recipes")));
        this.draft = draft;
        this.find = find;
        this.submit = submit;
    }

    @Override
    protected void init() {
        super.init();
        String term = input == null ? "" : input.getValue();
        control(277, 9, "×", tr("返回聊天", "Return to chat"), this::onClose);
        input = addRenderableWidget(new EditBox(font, left + 13, top + 34, 225, 18,
                Component.literal(tr("物品名或 ID", "Item name or ID"))));
        input.setMaxLength(128);
        input.setHint(Component.literal(tr("输入物品名或 ID，例如 活塞", "Find by name or ID, e.g. piston")));
        input.setValue(term);
        setInitialFocus(input);
        input.setResponder(value -> refresh(value, 0));
        control(243, 33, 53, tr("主手", "Held"), tr("查找主手物品", "Find the held item"), () -> {
            if (minecraft.player == null) return;
            ItemStack held = minecraft.player.getMainHandItem();
            if (!held.isEmpty()) input.setValue(BuiltInRegistries.ITEM.getKey(held.getItem()).toString());
            setFocused(input);
        }).active = minecraft.player != null && !minecraft.player.getMainHandItem().isEmpty();
        for (int i = 0; i < PER_PAGE; i++) {
            int row = i;
            int y = 61 + i * 25;
            views[i] = control(201, y, 44, tr("图解", "View"), tr("查看工作台摆法", "View crafting grid"),
                    () -> select(row, true));
            uses[i] = control(250, y, 44, tr("用途", "Uses"), tr("在聊天栏列出用途", "List uses in chat"),
                    () -> select(row, false));
        }
        previous = control(12, 190, "<", tr("上页", "Previous"), () -> showPage(page - 1));
        next = control(277, 190, ">", tr("下页", "Next"), () -> showPage(page + 1));
        refresh(term, page);
    }

    private void refresh(String term, int desired) {
        items = find.apply(term);
        showPage(Math.min(desired, Math.max(0, pages() - 1)));
    }

    private int pages() {
        return Math.ceilDiv(items.size(), PER_PAGE);
    }

    private void showPage(int index) {
        if (index < 0 || index >= Math.max(1, pages())) return;
        page = index;
        previous.active = page > 0;
        next.active = page + 1 < pages();
        for (int i = 0; i < PER_PAGE; i++) {
            int position = page * PER_PAGE + i;
            views[i].visible = uses[i].visible = position < items.size();
            icons[i] = ItemStack.EMPTY;
            if (views[i].visible) {
                try {
                    var id = ResourceLocation.parse(items.get(position).id());
                    icons[i] = BuiltInRegistries.ITEM.get(id).getDefaultInstance();
                } catch (RuntimeException ignored) {
                    // Some modded items need extra state for a default stack. Keep ID lookup available.
                }
            }
        }
    }

    private void select(int row, boolean view) {
        int index = page * PER_PAGE + row;
        if (index >= items.size()) return;
        submit.accept((view ? tr("图解 ", "view ") : tr("用途 ", "uses ")) + items.get(index).id());
        // Successful views replace this screen on the next client task. Otherwise show chat feedback.
        minecraft.tell(() -> {
            if (minecraft.screen == this) onClose();
        });
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (input.isFocused() && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            select(0, true);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && inside((int) x - left, (int) y - top, 12, 59, 186, PER_PAGE * 25)) {
            int row = ((int) y - top - 59) / 25;
            if (views[row].visible) {
                select(row, true);
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0 || !inside((int) x - left, (int) y - top, 0, 0, W, H)) return false;
        showPage(page + (vertical > 0 ? -1 : 1));
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        super.renderBackground(g, mx, my, delta);
        text(g, title.getString(), 13, 14, MINT);
        String count = items.size() + tr(" 项", " items");
        text(g, count, 266 - font.width(count), 14, MUTED);
        if (items.isEmpty()) {
            centered(g, tr("未找到物品，试试更短的名称或注册 ID", "No match. Try fewer letters or an item ID."), W / 2, 116, PAPER);
            return;
        }
        for (int i = 0; i < PER_PAGE && views[i].visible; i++) {
            int y = 59 + 25 * i;
            Entry entry = items.get(page * PER_PAGE + i);
            rect(g, 12, y, W - 24, 23, inside(mx - left, my - top, 12, y, W - 24, 23) ? 0xff30594f : 0xff20353a);
            rect(g, 14, y + 1, 21, 21, 0xff3a4d52);
            g.renderItem(icons[i], left + 17, top + y + 3);
            text(g, fit(entry.name(), 155), 40, y + 2, PAPER);
            text(g, fit(entry.id(), 155), 40, y + 13, MUTED);
            if (inside(mx - left, my - top, 12, y, 186, 23)
                    && (font.width(entry.id()) > 155 || font.width(entry.name()) > 155)) {
                setTooltipForNextRenderPass(Component.literal(entry.name() + "\n" + entry.id()));
            }
        }
        centered(g, (page + 1) + " / " + pages(), W / 2, 195, GOLD);
    }

    @Override
    public void onClose() {
        if (minecraft.level != null && minecraft.player != null) minecraft.setScreen(new ChatScreen(draft));
        else super.onClose();
    }
}

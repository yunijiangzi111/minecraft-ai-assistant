package mcassistant.ui;

import static mcassistant.ui.UiText.tr;

import mcassistant.core.local.RecipeQuery;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** One quantity control for crafting and processing. Never recalculate on partial keystrokes. */
abstract class QuantityPanel extends GuidePanel {
    private EditBox field;
    private IntConsumer apply;
    private IntSupplier current;

    QuantityPanel(Component title) {
        super(title);
    }

    @Override
    protected int panelHeight() { return 238; }

    protected void actions(Runnable plans, Runnable uses, Runnable send) {
        control(12, 212, 62, tr("我的方案", "Plans"), tr("本次连接的最近方案", "Recent plans from this session"), plans);
        control(78, 212, 63, tr("查用途", "Uses"), tr("在界面中查看产物", "Browse uses on screen"), uses);
        control(145, 212, 151, tr("发送到聊天栏", "Send to chat"),
                tr("只显示在自己的聊天栏，不发送给其他玩家", "Show this result in your own chat only"), send);
    }

    protected void quantity(IntSupplier current, IntConsumer apply) {
        this.current = current;
        this.apply = apply;
        control(57, 190, "-", tr("减少 1，按住 Shift 减少 64", "Subtract 1, hold Shift for 64"), () -> adjust(-1));
        control(118, 190, "+", tr("增加 1，按住 Shift 增加 64", "Add 1, hold Shift for 64"), () -> adjust(1));
        field = addRenderableWidget(new EditBox(font, left + 79, top + 190, 36, 19,
                Component.literal(tr("目标数量", "Target amount"))) {
            @Override
            public void renderWidget(GuiGraphics g, int mx, int my, float delta) {
                if (isFocused()) {
                    super.renderWidget(g, mx, my, delta);
                } else {
                    centered(g, Integer.toString(current.getAsInt()), 97, 195, PAPER);
                    rect(g, 81, 206, 32, 1, isHovered() ? MINT : EDGE);
                }
            }

            @Override
            public void setFocused(boolean focus) {
                boolean select = focus && !isFocused();
                super.setFocused(focus);
                if (select) {
                    setValue(Integer.toString(current.getAsInt()));
                    setCursorPosition(getValue().length());
                    setHighlightPos(0);
                }
            }
        });
        field.setFilter(value -> value.isEmpty() || value.matches("[1-9][0-9]{0,3}"));
        field.setTooltip(Tooltip.create(Component.literal(tr("点击输入 1–9999，回车应用，Esc 取消",
                "Enter 1–9999. Return to apply, Esc to cancel."))));
    }

    private void adjust(int direction) {
        apply.accept(Math.clamp(current.getAsInt() + direction * (hasShiftDown() ? 64 : 1), 1, RecipeQuery.MAX_AMOUNT));
    }

    private void finish(boolean commit) {
        String value = field.getValue();
        setFocused(null);
        if (commit && !value.isEmpty()) {
            int count = Integer.parseInt(value);
            if (count != current.getAsInt()) apply.accept(count);
        }
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (field.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_ESCAPE)) {
            finish(key != GLFW.GLFW_KEY_ESCAPE);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public final boolean mouseClicked(double x, double y, int button) {
        if (field.isFocused() && !field.isMouseOver(x, y)) finish(true);
        return click(x, y, button);
    }

    protected boolean click(double x, double y, int button) {
        return super.mouseClicked(x, y, button);
    }
}

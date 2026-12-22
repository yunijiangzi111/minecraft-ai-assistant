package mcassistant.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public abstract class GuidePanel extends Screen {
    protected static final int W = 308, H = 220, PER_PAGE = 5;
    protected static final int INK = 0xff101d23, EDGE = 0xff395156, PAPER = 0xfff5efdb;
    protected static final int MUTED = 0xffaac3c3, MINT = 0xff82e3c7, GOLD = 0xffffcd78;
    protected int left, top;

    GuidePanel(Component title) {
        super(title);
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - panelHeight()) / 2;
    }

    protected int panelHeight() { return H; }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fillGradient(0, 0, width, height, 0x6610181c, 0xa008111a);
        g.fill(left + 3, top + 4, left + W + 3, top + panelHeight() + 4, 0x80000000);
        g.fillGradient(left, top, left + W, top + panelHeight(), 0xff1b3035, INK);
        g.renderOutline(left, top, W, panelHeight(), 0xff668480);
        rect(g, 1, 1, W - 2, 2, MINT);
        rect(g, 1, 1, 42, 2, GOLD);
    }

    protected AbstractButton control(int x, int y, String label, String hint, Runnable action) {
        return control(x, y, 19, label, hint, action);
    }

    protected AbstractButton control(int x, int y, int size, String label, String hint, Runnable action) {
        var button = new AbstractButton(left + x, top + y, size, 19, Component.literal(label)) {
            @Override public void onPress() { action.run(); }
            @Override protected void renderWidget(GuiGraphics g, int mx, int my, float delta) {
                boolean bright = active && isHoveredOrFocused();
                g.fill(getX(), getY(), getX() + size, getY() + 19, bright ? MINT : 0xff263e42);
                g.renderOutline(getX(), getY(), size, 19, bright ? PAPER : EDGE);
                g.drawCenteredString(font, getMessage(), getX() + size / 2, getY() + 5, !active ? EDGE : bright ? INK : PAPER);
            }
            @Override protected void updateWidgetNarration(NarrationElementOutput output) {
                defaultButtonNarrationText(output);
            }
        };
        button.setTooltip(Tooltip.create(Component.literal(hint)));
        return addRenderableWidget(button);
    }

    protected void rect(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(left + x, top + y, left + x + w, top + y + h, color);
    }

    protected void text(GuiGraphics g, String s, int x, int y, int color) {
        g.drawString(font, s, left + x, top + y, color, false);
    }

    protected void centered(GuiGraphics g, String s, int x, int y, int color) {
        text(g, s, x - font.width(s) / 2, y, color);
    }

    protected String fit(String s, int width) {
        return font.width(s) <= width ? s : font.plainSubstrByWidth(s, width - font.width("…")) + "…";
    }

    protected static boolean inside(int x, int y, int left, int top, int w, int h) {
        return x >= left && x < left + w && y >= top && y < top + h;
    }
}

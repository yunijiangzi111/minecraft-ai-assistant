package mcassistant.ui;

import static mcassistant.ui.UiText.tr;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

final class ReadingScreen extends GuidePanel {
    private final Screen parent;
    private final String content;
    private final List<FormattedCharSequence> lines = new ArrayList<>();
    private static final int VISIBLE = 11;
    private int first;

    ReadingScreen(Screen parent, String title, String content) {
        super(Component.literal(title));
        this.parent = parent;
        this.content = content;
    }

    @Override protected void init() {
        super.init();
        lines.clear();
        for (var part : content.split("\\R"))
            lines.addAll(font.split(Component.literal(part), 276));
        first = Math.clamp(first, 0, Math.max(0, lines.size() - VISIBLE));
        control(12, 10, "<", tr("返回", "Back"), this::onClose);
        control(277, 10, "×", tr("关闭", "Close"), () -> minecraft.setScreen(null));
        if (lines.size() > VISIBLE) {
            control(12, 190, "<", tr("上页", "Previous"), () -> move(-VISIBLE)).active = first > 0;
            control(277, 190, ">", tr("下页", "Next"), () -> move(VISIBLE)).active = first + VISIBLE < lines.size();
        }
    }

    private void move(int n) { first += n; rebuildWidgets(); }
    @Override public boolean mouseScrolled(double x, double y, double h, double v) {
        if (v == 0 || lines.size() <= VISIBLE) return false;
        move(v > 0 ? -1 : 1);
        return true;
    }
    @Override public void onClose() { minecraft.setScreen(minecraft.level == null ? null : parent); }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        super.renderBackground(g, mx, my, delta);
        text(g, fit(title.getString(), 230), 39, 15, MINT);
        rect(g, 12, 34, 284, 1, EDGE);
        for (int i = 0; i < VISIBLE && first + i < lines.size(); i++)
            g.drawString(font, lines.get(first + i), left + 15, top + 43 + 13 * i, PAPER, false);
        if (lines.size() > VISIBLE) centered(g, (first + 1) + " – " + (first + VISIBLE) + " / " + lines.size(), W / 2, 195, GOLD);
    }
}

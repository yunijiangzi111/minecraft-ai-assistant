package mcassistant.ui;

import static mcassistant.ui.UiText.tr;

import mcassistant.core.local.LocalAnswer;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.local.RecipeQuery.Kind;
import mcassistant.probe.RecipeDesk;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/** Read-only local results. Numeric links in a usage report become clickable item rows. */
public final class ReportScreen extends GuidePanel {
    private final RecipeDesk desk;
    private final Screen parent;
    private final RecipeQuery query;
    private final LocalAnswer answer;
    private final List<FormattedCharSequence> rows = new ArrayList<>();
    private final List<RecipeQuery.Link> outputs = new ArrayList<>();
    private final List<RecipeQuery.Link> actions = new ArrayList<>();
    private final boolean uses;
    private int offset, linkPage;
    private static final int VISIBLE = 7;

    public ReportScreen(RecipeDesk desk, Screen parent, RecipeQuery query, LocalAnswer answer) {
        super(Component.literal(answer.isAvailable() ? answer.lines().getFirst() : RecipeDesk.name(query.target())));
        this.desk = desk;
        this.parent = parent;
        this.query = query;
        this.answer = answer;
        this.uses = query.kind() == Kind.USES;
        for (var link : answer.links()) {
            if (uses && link.label().matches("[1-5]")) outputs.add(link);
            else actions.add(link);
        }
    }

    @Override
    protected void init() {
        super.init();
        control(12, 10, "<", tr("返回", "Back"), this::onClose);
        control(277, 10, "×", tr("关闭", "Close"), () -> minecraft.setScreen(null));
        if (uses && !outputs.isEmpty()) {
            for (int i = 0; i < outputs.size(); i++) {
                var link = outputs.get(i);
                boolean mod = link.query().kind() == Kind.USES;
                String label = mod ? answer.lines().get(i + 1).replaceFirst("^[0-9]+\\. ", "")
                        : RecipeDesk.name(link.query().target());
                String hint = mod ? tr("按模组筛选", "Filter by mod") : label + "\n" + link.query().target();
                control(41, 36 + 24 * i, 254, fit(label, 240), hint, () -> {
                    var selected = link.query();
                    if (!mod) selected = new RecipeQuery(Kind.VIEW, selected.target(), 1, 1);
                    desk.open(selected, mod ? parent : this, 95);
                });
            }
        } else {
            rows.clear();
            var lines = answer.isAvailable() ? answer.lines().subList(1, answer.lines().size())
                    : List.of(answer.unavailableReason());
            for (String line : lines) rows.addAll(font.split(Component.literal(line), 257));
            offset = Math.clamp(offset, 0, Math.max(rows.size() - VISIBLE, 0));
            if (rows.size() > VISIBLE) {
                control(277, 37, "▲", tr("向上", "Scroll up"), () -> scroll(-VISIBLE)).active = offset > 0;
                control(277, 116, "▼", tr("向下", "Scroll down"), () -> scroll(VISIBLE)).active = offset + VISIBLE < rows.size();
            }
        }
        boolean rowList = uses && !outputs.isEmpty();
        int perPage = rowList ? 4 : 8;
        int count = Math.min(perPage, actions.size() - perPage * linkPage);
        for (int i = 0; i < count; i++) {
            var link = actions.get(perPage * linkPage + i);
            var next = link.query();
            boolean replace = next.kind() == query.kind() && next.target().equals(query.target());
            int cols = Math.min(4, count - i / 4 * 4);
            int cell = 288 / cols;
            control(12 + i % 4 * cell, (rowList ? 157 : 141) + 22 * (i / 4), cell - 4,
                    fit(link.label(), cell - 10), link.label(), () -> desk.open(next, replace ? parent : this, 95));
        }
        if (actions.size() > perPage)
            control(81, 189, 62, tr("更多", "More"), tr("切换操作", "More actions"), () -> {
                linkPage = (linkPage + 1) % Math.ceilDiv(actions.size(), perPage);
                rebuildWidgets();
            });
        control(12, 189, 65, tr("我的方案", "Plans"), tr("本次连接的方案", "Recent plans"), () -> desk.plans(this));
        control(147, 189, 149, tr("发送到聊天栏", "Send to chat"),
                tr("只发送到自己的聊天栏", "Display in your own chat only"), () -> desk.print(answer)).active = answer.isAvailable();
    }

    private void scroll(int n) {
        offset = Math.clamp(offset + n, 0, Math.max(0, rows.size() - VISIBLE));
        rebuildWidgets();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy == 0 || rows.size() <= VISIBLE) return false;
        scroll(dy > 0 ? -1 : 1);
        return true;
    }

    @Override
    public void onClose() { minecraft.setScreen(minecraft.level == null ? null : parent); }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        super.renderBackground(g, mx, my, delta);
        text(g, fit(title.getString(), 233), 38, 15, MINT);
        if (inside(mx - left, my - top, 38, 7, 233, 24))
            setTooltipForNextRenderPass(Component.literal(title.getString() + "\n" + query.target()));
        rect(g, 12, 32, W - 24, 1, EDGE);
        if (!outputs.isEmpty()) {
            for (int i = 0; i < outputs.size(); i++) {
                int y = 36 + 24 * i;
                rect(g, 13, y, 22, 19, 0xff3a4d52);
                var row = outputs.get(i).query();
                if (row.kind() == Kind.USES) centered(g, "@", 24, y + 5, GOLD);
                else g.renderItem(RecipeDesk.icon(row.target()), left + 16, top + y + 1);
            }
        } else {
            for (int i = 0; i < VISIBLE && i + offset < rows.size(); i++) {
                int y = 37 + i * 14;
                if (i % 2 == 0) rect(g, 12, y - 1, 261, 14, 0xff20353a);
                g.drawString(font, rows.get(i + offset), left + 15, top + y + 2, i + offset == 0 ? GOLD : PAPER, false);
            }
        }
    }
}

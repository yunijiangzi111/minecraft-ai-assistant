package mcassistant.ui;

import static mcassistant.ui.UiText.tr;

import mcassistant.core.ChatText;
import mcassistant.core.local.PrivateRequest;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.local.TerminalSession;
import mcassistant.probe.AssistantRuntime;
import mcassistant.probe.EquippedPacks;
import mcassistant.probe.RecipeDesk;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

final class JournalScreen extends GuidePanel {
    private record Entry(String label, String hint, Runnable action) {}
    private final AssistantRuntime runtime;
    private final Screen parent;
    private final PrivateRequest section;
    private final List<Entry> entries = new ArrayList<>();
    private final List<Entry> packLines = new ArrayList<>();
    private final TerminalSession session;
    private int page;
    private String summary, empty;
    private boolean confirm;

    JournalScreen(AssistantRuntime runtime, Screen parent, PrivateRequest section) {
        super(Component.literal(switch (section) {
            case PLANS -> tr("我的方案", "My plans");
            case PACK -> tr("饰品背包", "Equipped packs");
            case POSITION -> tr("位置", "Position");
            case RECOMMEND -> tr("AI 推荐方案", "AI suggestions");
            default -> tr("AI 聊天记录", "AI history");
        }));
        this.runtime = runtime;
        this.parent = parent;
        this.section = section;
        this.session = runtime.session();
        if (section == PrivateRequest.PACK) readPacks();
    }

    @Override protected void init() {
        super.init();
        entries.clear();
        summary = tr("仅保留本次连接，离开世界后清空。", "Local to this session. Cleared on disconnect.");
        empty = tr("本次连接还没有记录", "Nothing recorded this session");
        control(12, 10, "<", tr("返回", "Back"), this::onClose);
        control(277, 10, "×", tr("关闭", "Close"), () -> minecraft.setScreen(null));
        switch (section) {
            case PLANS -> plans();
            case POSITION -> positions();
            case PACK -> packs();
            default -> history();
        }
        page = Math.clamp(page, 0, Math.max(0, pages() - 1));
        for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < entries.size(); i++) {
            var entry = entries.get(page * PER_PAGE + i);
            int row = i;
            var button = new AbstractButton(left + 12, top + 54 + i * 25, 284, 23, Component.literal(entry.label())) {
                @Override public void onPress() { entry.action().run(); }
                @Override protected void renderWidget(GuiGraphics g, int mx, int my, float delta) {
                    int x = getX(), y = getY();
                    boolean bright = isHoveredOrFocused();
                    g.fill(x, y, x + 284, y + 23, bright ? 0xff335550 : 0xff20373c);
                    g.fill(x, y, x + 2, y + 23, bright ? GOLD : EDGE);
                    g.drawString(font, Integer.toString(page * PER_PAGE + row + 1), x + 6, y + 7, MINT, false);
                    g.drawString(font, fit(entry.label(), 242), x + 24, y + 7, PAPER, false);
                    g.drawString(font, ">", x + 272, y + 7, bright ? GOLD : MUTED, false);
                }
                @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }
            };
            button.setTooltip(Tooltip.create(Component.literal(entry.hint())));
            addRenderableWidget(button);
        }
        control(12, 189, "<", tr("上页", "Previous"), () -> move(-1)).active = page > 0;
        control(100, 189, ">", tr("下页", "Next"), () -> move(1)).active = page + 1 < pages();
    }

    private void clear(Runnable action) {
        control(206, 10, 66, confirm ? tr("确认清空", "Confirm") : tr("清空", "Clear"),
                tr("仅清空本页的会话记录", "Clear this list in the current session"), () -> {
                    if (confirm) action.run();
                    confirm = !confirm;
                    rebuildWidgets();
                });
    }

    private static String kind(RecipeQuery.Kind kind) {
        return switch (kind) {
            case STOCK -> tr("缺料", "Missing");
            case PROCESS -> tr("工序", "Process");
            case SUPPLY -> tr("备料", "Supplies");
            case COMPARE -> tr("比较", "Compare");
            case CAPACITY -> tr("能做多少", "Capacity");
            case MACHINE_CAPACITY -> tr("能加工多少", "Machine capacity");
            default -> tr("工作台", "Crafting");
        };
    }

    private void plans() {
        summary = tr("点方案可重新核对，最多保留最近 24 个。", "Reopen to recheck. Last 24 plans this session.");
        empty = tr("打开图解或查缺料后，方案就会出现在这里。", "View a recipe or check stock to start a plan.");
        for (var plan : session.plans()) {
            var query = plan.query();
            String label = RecipeDesk.name(query.target()) + " ×" + query.amount() + "  ·  " + kind(query.kind())
                    + " #" + query.page() + (query.kind() == RecipeQuery.Kind.SUPPLY ? " · " + plan.confidence() + "%" : "");
            entries.add(new Entry(label, label + "\n" + query.target(),
                    () -> runtime.desk().open(query, this, plan.confidence())));
        }
        if (!entries.isEmpty()) clear(session::clearPlans);
        control(131, 189, 165, tr("查找新配方", "Find a recipe"), tr("打开配方浏览器", "Open recipe browser"),
                () -> runtime.desk().browse("", this));
    }

    private void history() {
        boolean suggested = section == PrivateRequest.RECOMMEND;
        if (suggested) {
            summary = tr("按提问中的“推荐、方案、搭配”筛选本次对话。", "Suggestions filtered by the wording of your prompts.");
            empty = tr("起草推荐问题，确认后再发给模型。", "Draft a question and send it when ready.");
        }
        for (var exchange : session.history()) {
            if (suggested && !exchange.recommendation()) continue;
            entries.add(new Entry(exchange.question(), exchange.question(), () ->
                    minecraft.setScreen(new ReadingScreen(this, title.getString(),
                            tr("我  ·  ", "You  ·  ") + exchange.question() + "\n\nAI  ·  " + exchange.answer()))));
        }
        if (!suggested && !entries.isEmpty()) clear(session::clearHistory);
        String draft = suggested ? tr("/ai 请推荐一套建筑方案，风格是 ", "/ai Please suggest a building plan for ") : "/ai ";
        control(131, 189, 165, suggested ? tr("起草推荐问题", "Draft a request") : tr("新对话", "Ask AI"),
                tr("只预填，提交后可能计费", "Draft only. Sending may cost tokens."),
                () -> minecraft.setScreen(new ChatScreen(draft)));
    }

    private void packNote(String note) {
        packLines.add(new Entry(note, note, () -> minecraft.setScreen(new ReadingScreen(this, title.getString(), note))));
    }

    private void readPacks() {
        packLines.clear();
        var result = EquippedPacks.read();
        if (!result.problem().isEmpty()) { packNote(result.problem()); return; }
        if (result.packs().isEmpty()) {
            packNote(tr("未检测到可识别的饰品背包，请核对穿戴栏。", "No recognized backpack in functional Curios slots."));
            return;
        }
        record Stored(String id, String name) {}
        for (var pack : result.packs()) {
            if (!pack.readable()) {
                packNote(pack.name() + tr(" · 内容未同步或不可读，未计入。", " · Unsynced or unreadable, excluded."));
                continue;
            }
            packNote(pack.name() + (pack.syncedCopy() ? tr(" · 最近同步副本，可能有延迟", " · Last synced copy, may lag")
                    : tr(" · 客户端可见内容", " · Client-visible slots")));
            var counts = new LinkedHashMap<Stored, Long>();
            var names = new LinkedHashMap<String, Integer>();
            for (var stack : pack.items()) {
                String id = runtime.desk().query(stack, RecipeQuery.Kind.RECIPE, 1, 1).target();
                String name;
                try { name = ChatText.flatten(stack.getHoverName().getString()); }
                catch (RuntimeException | LinkageError e) { name = ""; }
                if (name.isBlank() || name.equals(stack.getItem().getDescriptionId())) name = RecipeDesk.name(id);
                var item = new Stored(id, name);
                if (!counts.containsKey(item)) names.merge(name, 1, Integer::sum);
                counts.merge(item, (long) stack.getCount(), Long::sum);
            }
            if (counts.isEmpty()) packNote(tr("已读到的储物格内没有物品。", "No items in the readable storage slots."));
            counts.forEach((item, count) -> {
                String label = item.name() + " ×" + count;
                String detail = names.get(item.name()) > 1 ? " · " + item.id() : "";
                packLines.add(new Entry(label + detail, label + "\n" + item.id() + tr("\n点击查配方", "\nClick for recipes"),
                        () -> runtime.desk().open(new RecipeQuery(RecipeQuery.Kind.RECIPE, item.id(), 1, 1), this, 95)));
            });
        }
    }

    private void packs() {
        summary = tr("当前玩家 · 仅已同步储物格 · 点物品查配方", "Your synced slots only · Click for recipes");
        entries.addAll(packLines);
        control(131, 189, 165, tr("重新读取", "Refresh"), tr("再次查看本机可见内容", "Inspect client data again"), () -> {
            readPacks();
            page = 0;
            rebuildWidgets();
        });
    }

    private TerminalSession.Point point() {
        var pos = minecraft.player.blockPosition();
        return new TerminalSession.Point(minecraft.level.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ());
    }

    private String coordinates(TerminalSession.Point p) {
        String dimension = switch (p.dimension()) {
            case "minecraft:overworld" -> tr("主世界", "Overworld");
            case "minecraft:the_nether" -> tr("下界", "Nether");
            case "minecraft:the_end" -> tr("末地", "The End");
            default -> p.dimension();
        };
        return dimension + "  ·  X " + p.x() + "   Y " + p.y() + "   Z " + p.z();
    }

    private void positions() {
        empty = tr("标记仅本次连接有效，不发布坐标。", "Marks are private and last until disconnect.");
        for (var p : session.points()) {
            String label = coordinates(p);
            entries.add(new Entry(label, label, () -> minecraft.setScreen(new ReadingScreen(this, title.getString(), label))));
        }
        if (!entries.isEmpty()) clear(session::clearPoints);
        control(131, 189, 165, tr("标记当前位置", "Mark position"), tr("仅当前连接保留", "Just for this session"), () -> {
            if (minecraft.player != null && minecraft.level != null) session.mark(point());
            page = 0;
            rebuildWidgets();
        });
    }

    private int pages() { return Math.max(1, Math.ceilDiv(entries.size(), PER_PAGE)); }
    private void move(int amount) { page = Math.clamp(page + amount, 0, pages() - 1); confirm = false; rebuildWidgets(); }
    @Override public boolean mouseScrolled(double x, double y, double h, double v) {
        if (v == 0 || pages() == 1) return false;
        move(v > 0 ? -1 : 1);
        return true;
    }
    @Override public void onClose() { minecraft.setScreen(minecraft.level == null ? null : parent); }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        super.renderBackground(g, mx, my, delta);
        text(g, title.getString(), 39, 15, MINT);
        if (section == PrivateRequest.POSITION && minecraft.level != null && minecraft.player != null) summary = coordinates(point());
        text(g, fit(summary, 282), 13, 36, MUTED);
        if (inside(mx - left, my - top, 12, 33, 284, 16)) setTooltipForNextRenderPass(Component.literal(summary));
        if (entries.isEmpty()) centered(g, fit(empty, 285), W / 2, 108, PAPER);
        centered(g, (page + 1) + " / " + pages(), 65, 195, GOLD);
    }
}

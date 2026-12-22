package mcassistant.ui;

import static mcassistant.ui.UiText.tr;

import mcassistant.core.local.PrivateRequest;
import mcassistant.probe.AssistantRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

/** A compact launcher. Its home page never reads inventories, location, screenshots or model services. */
public final class TerminalScreen extends GuidePanel {
    private record App(PrivateRequest route, String name, String hint, int accent, int[] icon) {}
    private final AssistantRuntime runtime;
    private final String draft;
    private String model;
    private static final int PANEL = 226;
    private static final int HEIGHT = 234;

    public TerminalScreen(AssistantRuntime runtime, String draft) {
        super(Component.literal(tr("随身终端", "Field terminal")));
        this.runtime = runtime;
        this.draft = draft;
    }

    private static App[] apps() {
        return new App[] {
                new App(PrivateRequest.NONE, tr("配方", "Recipes"), tr("查配方、用途和缺料", "Crafting, uses and shortages"), MINT,
                        new int[]{511,273,273,273,511,273,273,273,511}),
                new App(PrivateRequest.PLANS, tr("方案", "Plans"), tr("按当前库存重新打开方案", "Reopen a plan with current stock"), GOLD,
                        new int[]{124,214,511,257,381,257,381,257,511}),
                new App(PrivateRequest.PACK, tr("饰品背包", "Backpack"), tr("只读取自己已同步的背包", "Read your synced pack locally"), 0xffeeac87,
                        new int[]{56,68,254,130,511,387,443,427,254}),
                new App(PrivateRequest.MAP, tr("地图", "Map"), tr("打开 Xaero 世界地图", "Open Xaero's World Map"), 0xff9bd8f7,
                        new int[]{64,230,349,341,341,341,373,206,4}),
                new App(PrivateRequest.POSITION, tr("位置", "Position"), tr("查看坐标和临时标记", "Coordinates and temporary marks"), 0xfffe9f97,
                        new int[]{124,130,313,297,313,130,68,40,16}),
                new App(PrivateRequest.PALETTE, tr("建筑搭配", "Palettes"), tr("按风格挑选方块和配色", "Block combinations by style"), 0xffb5db95,
                        new int[]{16,56,108,198,387,130,186,170,238}),
                new App(PrivateRequest.HISTORY, tr("对话", "History"), tr("本次连接的 AI 问答", "AI replies from this session"), 0xff9abfff,
                        new int[]{511,257,257,341,257,257,479,80,96}),
                new App(PrivateRequest.RECOMMEND, tr("AI 推荐", "AI plans"), tr("查看推荐或起草新问题", "Read suggestions or draft a request"), 0xffdec2ff,
                        new int[]{16,16,56,108,455,108,56,16,16}),
                new App(PrivateRequest.GALLERY, tr("截图图库", "Gallery"), tr("只在本机预览本实例截图", "View screenshots from this instance locally"), 0xff71d5c9,
                        new int[]{511,257,265,289,337,395,261,257,511})
        };
    }

    @Override
    protected void init() {
        model = runtime.settings().isConfigured() ? runtime.configuredId("ai") : tr("本地工具可用", "Local tools ready");
        left = (width - PANEL) / 2;
        top = (height - HEIGHT) / 2;
        control(195, 10, "×", tr("关闭终端", "Close terminal"), this::onClose);
        var apps = apps();
        for (int i = 0; i < apps.length; i++) {
            App app = apps[i];
            int x = 12 + i % 3 * 69;
            int y = 43 + i / 3 * 51;
            var tile = new AbstractButton(left + x, top + y, 64, 47, Component.literal(app.name())) {
                @Override public void onPress() { launch(runtime, app.route(), TerminalScreen.this); }
                @Override protected void renderWidget(GuiGraphics g, int mx, int my, float delta) {
                    boolean focus = isHoveredOrFocused();
                    int X = getX(), Y = getY();
                    if (focus) {
                        g.fill(X, Y, X + 64, Y + 47, 0xff2b4549);
                        g.renderOutline(X, Y, 64, 47, app.accent());
                    }
                    int center = X + 32, top = Y + 4;
                    g.fill(center - 14, top + 2, center + 14, top + 26, 0xff233d43);
                    g.fill(center - 12, top, center + 12, top + 28, 0xff233d43);
                    g.fill(center - 11, top + 26, center + 11, top + 28, 0xff365357);
                    for (int row = 0; row < 9; row++) for (int col = 0; col < 9; col++) {
                        if ((app.icon()[row] & (256 >> col)) == 0) continue;
                        int px = center - 9 + col * 2, py = top + 4 + row * 2;
                        g.fill(px, py, px + 2, py + 2, app.accent());
                    }
                    g.drawCenteredString(font, getMessage(), center, Y + 35, focus ? app.accent() : PAPER);
                }
                @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }
            };
            tile.setTooltip(Tooltip.create(Component.literal(app.hint())));
            addRenderableWidget(tile);
        }
        control(12, 205, 124, tr("AI 对话", "Ask AI"), tr("打开聊天栏，按回车才提交", "Review the draft, then press Enter"),
                () -> minecraft.setScreen(new ChatScreen(draft == null || draft.isBlank() ? "/ai " : draft)));
        control(141, 205, 73, tr("设置", "Settings"), tr("模型与接口", "Models and providers"),
                () -> minecraft.setScreen(new SettingsScreen(runtime, this)));
    }

    public static void launch(AssistantRuntime runtime, PrivateRequest which, Screen parent) {
        var game = Minecraft.getInstance();
        if (game.player == null || game.level == null) return;
        runtime.searchFlow().invalidate();
        switch (which) {
            case HOME -> runtime.openTerminal(null);
            case NONE -> runtime.desk().browse("", parent);
            case MAP -> openMap(parent);
            case PALETTE -> game.setScreen(new PaletteScreen(runtime, parent));
            case GALLERY -> game.setScreen(new GalleryScreen(parent, runtime.gameDir()));
            default -> game.setScreen(new JournalScreen(runtime, parent, which));
        }
    }

    private static void openMap(Screen parent) {
        var game = Minecraft.getInstance();
        // Only the optional map's existing client session. Never load a world, teleport or simulate a keypress.
        try {
            Class<?> type = Class.forName("xaero.map.WorldMapSession");
            Object session = type.getMethod("getCurrentSession").invoke(null);
            if (session != null && game.getCameraEntity() != null) {
                Object processor = type.getMethod("getMapProcessor").invoke(session);
                if (processor != null) {
                    var ctor = Class.forName("xaero.map.gui.GuiMap").asSubclass(Screen.class)
                            .getConstructor(Screen.class, Screen.class, Class.forName("xaero.map.MapProcessor"), Entity.class);
                    game.setScreen(ctor.newInstance(parent, parent, processor, game.getCameraEntity()));
                    return;
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            // A changed or absent optional integration must not prevent opening the other apps.
        }
        String key = "";
        for (var mapping : game.options.keyMappings)
            if (mapping.getName().equals("gui.xaero_open_map") && !mapping.isUnbound())
                key = tr("  地图键 ", "  Map key ") + mapping.getTranslatedKeyMessage().getString();
        game.setScreen(new ReadingScreen(parent, tr("地图", "Map"),
                tr("Xaero 世界地图未就绪或版本不兼容。", "Xaero's World Map is unavailable or incompatible.") + key));
    }

    @Override
    public void onClose() { minecraft.setScreen(draft != null && minecraft.player != null ? new ChatScreen(draft) : null); }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        g.fillGradient(0, 0, width, height, 0x5010181c, 0xae08111a);
        rect(g, 2, 3, PANEL, HEIGHT, 0x8010181c);
        g.fillGradient(left, top, left + PANEL, top + HEIGHT, 0xff1a3439, 0xff0d181f);
        g.renderOutline(left, top, PANEL, HEIGHT, 0xff6a8786);
        rect(g, 1, 1, PANEL - 2, 2, MINT);
        rect(g, 1, 1, 44, 2, GOLD);
        text(g, title.getString(), 14, 11, PAPER);
        text(g, fit("/ai  ·  " + model, 177), 14, 24, MINT);
        rect(g, 12, 38, 202, 1, EDGE);
        rect(g, 12, 198, 202, 1, EDGE);
    }
}

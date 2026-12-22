package mcassistant.ui;

import static mcassistant.ui.UiText.tr;

import mcassistant.core.local.RecipeQuery;
import mcassistant.probe.AssistantRuntime;
import mcassistant.probe.RecipeDesk;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Local design recipes. Blocks are resolved from the running game, not placed or granted. */
final class PaletteScreen extends GuidePanel {
    private record Palette(String name, String tip, List<String> blocks, int[] colors) {}
    private final AssistantRuntime runtime;
    private final Screen parent;
    private int page;

    private final List<Palette> palettes = List.of(
            new Palette(tr("樱林小筑", "Cherry grove"), tr("白墙留大面，粉木收檐，深色柱脚落地。", "White walls, pink eaves and dark footings."),
                    List.of("calcite", "stripped_cherry_log", "cherry_stairs", "deepslate_bricks", "lantern"),
                    new int[]{0xffe2e1dc,0xffd19d96,0xffeabac1,0xff4e4d56,0xffefaa50}),
            new Palette(tr("黄铜工坊", "Brass workshop"), tr("砖墙每隔五格立柱，铜檐跟着窗线走。", "Space pillars every five blocks. Align copper eaves to the windows."),
                    List.of("bricks", "polished_andesite", "cut_copper_stairs", "polished_deepslate", "copper_bulb"),
                    new int[]{0xffab6555,0xff8b8e8b,0xffbc704b,0xff42434b,0xffeb9850}),
            new Palette(tr("杉木山屋", "Spruce lodge"), tr("石基顺坡分层，屋顶挑出一格遮住横梁。", "Step the base along the slope. Extend the roof by one block."),
                    List.of("spruce_planks", "stripped_spruce_log", "dark_oak_stairs", "mossy_cobblestone", "lantern"),
                    new int[]{0xff97704a,0xff745336,0xff503221,0xff65755c,0xffeeb159}),
            new Palette(tr("海港白塔", "Harbor tower"), tr("每层收窄一格，蓝绿屋顶衬托暖白塔身。", "Taper each level. Use a teal roof above pale walls."),
                    List.of("smooth_quartz", "stripped_birch_log", "dark_prismarine_stairs", "stone_bricks", "sea_lantern"),
                    new int[]{0xffe7e2dc,0xffc5b385,0xff315c50,0xff777777,0xffabded2}),
            new Palette(tr("玄武岩堡", "Basalt keep"), tr("竖向玄武岩拉高墙体，窗洞内退一格。", "Use vertical basalt and recess the windows by one block."),
                    List.of("deepslate_tiles", "polished_basalt", "polished_blackstone_brick_stairs", "blackstone", "soul_lantern"),
                    new int[]{0xff393940,0xff53525f,0xff302530,0xff28232a,0xff5acbce}),
            new Palette(tr("沙丘庭院", "Dune courtyard"), tr("陶瓦只做窗带，平顶外圈留一格矮墙。", "Use terracotta bands and a low parapet around the roof."),
                    List.of("smooth_sandstone", "orange_terracotta", "cut_sandstone_slab", "red_sandstone", "shroomlight"),
                    new int[]{0xffe6d6a4,0xffa85829,0xffdcc78f,0xffba632c,0xffffae66}));

    PaletteScreen(AssistantRuntime runtime, Screen parent) {
        super(Component.literal(tr("建筑搭配", "Block palettes")));
        this.runtime = runtime;
        this.parent = parent;
    }

    private void move(int delta) { page = Math.floorMod(page + delta, palettes.size()); rebuildWidgets(); }

    @Override protected void init() {
        super.init();
        control(12, 10, "<", tr("返回", "Back"), this::onClose);
        control(277, 10, "×", tr("关闭", "Close"), () -> minecraft.setScreen(null));
        var choice = palettes.get(page);
        for (int i = 0; i < choice.blocks().size(); i++) {
            String id = "minecraft:" + choice.blocks().get(i);
            control(235, 57 + i * 24, 60, tr("配方", "Recipe"), RecipeDesk.name(id) + "\n" + id,
                    () -> runtime.desk().open(new RecipeQuery(RecipeQuery.Kind.RECIPE, id, 1, 1), this, 95))
                    .active = !RecipeDesk.icon(id).isEmpty();
        }
        control(12, 189, "<", tr("上组搭配", "Previous"), () -> move(-1));
        control(277, 189, ">", tr("下组搭配", "Next"), () -> move(1));
    }

    @Override public boolean mouseScrolled(double x, double y, double h, double v) {
        if (v == 0) return false;
        move(v > 0 ? -1 : 1);
        return true;
    }
    @Override public void onClose() { minecraft.setScreen(minecraft.level == null ? null : parent); }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        super.renderBackground(g, mx, my, delta);
        var choice = palettes.get(page);
        text(g, title.getString() + "  /  " + choice.name(), 38, 15, MINT);
        String count = (page + 1) + " / " + palettes.size();
        text(g, count, 266 - font.width(count), 15, GOLD);
        int[] spans = {119, 57, 55, 33, 20};
        String[] roles = {tr("墙面", "Wall"), tr("立柱", "Frame"), tr("屋顶", "Roof"), tr("地基", "Base"), tr("灯光", "Light")};
        int x = 12;
        for (int i = 0; i < choice.blocks().size(); i++) {
            int y = 56 + i * 24;
            rect(g, x, 35, spans[i], 12, choice.colors()[i]);
            x += spans[i];
            rect(g, 12, y, 219, 21, 0xff20373c);
            rect(g, 12, y, 4, 21, choice.colors()[i]);
            text(g, roles[i], 22, y + 6, MUTED);
            String id = "minecraft:" + choice.blocks().get(i);
            g.renderItem(RecipeDesk.icon(id), left + 61, top + y + 2);
            text(g, fit(RecipeDesk.name(id), 143), 83, y + 6, PAPER);
        }
        centered(g, fit(choice.tip(), 233), W / 2, 195, GOLD);
        if (inside(mx - left, my - top, 33, 186, 241, 25))
            setTooltipForNextRenderPass(Component.literal(choice.tip()));
    }
}

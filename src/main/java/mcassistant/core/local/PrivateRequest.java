package mcassistant.core.local;

import java.util.Locale;
import java.util.regex.Pattern;

/** Private tools take precedence over the one-shot web switch, including the explicit search command. */
public enum PrivateRequest {
    NONE, HOME, PLANS, PACK, PALETTE, POSITION, HISTORY, GALLERY, RECOMMEND, MAP;

    private static final Pattern BACKPACK = Pattern.compile(
            "(?iu)(?:饰品(?:栏)?|背饰|穿戴|装备|身上|我的?|看看|查|读取|查看|打开|检查|能看到|里面|里有|内容|物品栏|装了|有什么|能看|能读).{0,36}(?:背包|背囊)"
            + "|(?:背包|背囊).{0,40}(?:里|内容|有什么|装了|物品|能看到|读到|读取|能看|能读|饰品|背饰)"
            + "|(?:my|equipped|wearing|curios?|read|check|show|see|inside)\\b.{0,50}\\bbackpack\\b"
            + "|\\bbackpack\\b.{0,40}\\b(?:inventory|contents?|slots?|equipped|curios?|what)\\b");

    public static boolean matches(String text) { return parse(text) != NONE; }

    public static PrivateRequest parse(String raw) {
        if (raw == null || raw.isBlank()) return NONE;
        String text = raw.strip().toLowerCase(Locale.ROOT);
        if (text.length() > 256) return NONE;
        return switch (text) {
            case "终端", "打开终端", "terminal" -> HOME;
            case "方案", "我的方案", "最近方案", "plans" -> PLANS;
            case "背包", "背饰", "饰品背包", "背饰背包", "下界合金背包", "backpack", "bag" -> PACK;
            case "建筑", "建筑搭配", "建筑推荐", "建筑方块", "方块搭配", "palette", "building" -> PALETTE;
            case "坐标", "位置", "我的位置", "position", "coords" -> POSITION;
            case "聊天记录", "对话记录", "history" -> HISTORY;
            case "截图", "图库", "截图图库", "gallery" -> GALLERY;
            case "推荐方案", "ai推荐方案", "recommendations" -> RECOMMEND;
            case "地图", "map" -> MAP;
            default -> {
                if (RecipeQuery.parse(text) != null) yield NONE;
                yield BACKPACK.matcher(text).find() ? PACK : NONE;
            }
        };
    }
}

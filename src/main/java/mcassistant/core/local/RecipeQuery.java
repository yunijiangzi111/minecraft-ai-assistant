package mcassistant.core.local;

import static mcassistant.core.Messages.tr;

import java.util.regex.Pattern;

/** Explicit, private recipe commands. A trailing #N selects a recipe or output page. */
public record RecipeQuery(Kind kind, String target, int amount, int page, String namespace) {
    public RecipeQuery(Kind kind, String target, int amount, int page) {
        this(kind, target, amount, page, "");
    }

    public enum Kind { PLAN, VIEW, USES, RECIPE }
    public static final int MAX_AMOUNT = 9999;
    private static final Pattern COMMAND = Pattern.compile("(?i)(材料|摆法|用途|图解|plan|grid|uses|view)(?:\\s+(.*))?");
    private static final Pattern PAGE = Pattern.compile("(?:^|\\s+)#(\\S*)$");
    private static final Pattern FILTER = Pattern.compile("(?:^|\\s+)@(\\S*)$");
    private static final Pattern AMOUNT = Pattern.compile("([0-9]+)\\s+(.+)");
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    /** Unknown verbs fall through to existing lookups. Malformed commands stay local. */
    public static RecipeQuery parse(String text) {
        var match = COMMAND.matcher(text.strip());
        if (!match.matches()) return null;
        String verb = match.group(1);
        String target = match.group(2) == null ? "" : match.group(2).strip();
        int page = 1;
        var suffix = PAGE.matcher(target);
        if (suffix.find()) {
            page = number(suffix.group(1));
            target = target.substring(0, suffix.start()).strip();
        }
        Kind kind = verb.equals("用途") || verb.equalsIgnoreCase("uses") ? Kind.USES : Kind.PLAN;
        if (verb.equals("图解") || verb.equalsIgnoreCase("view")) kind = Kind.VIEW;
        int amount = 1;
        if (kind == Kind.VIEW || verb.equals("材料") || verb.equalsIgnoreCase("plan")) {
            var quantity = AMOUNT.matcher(target);
            if (quantity.matches()) {
                amount = number(quantity.group(1));
                target = quantity.group(2).strip();
            } else if (kind != Kind.VIEW) {
                amount = 0;
            }
        }
        String namespace = "";
        var filter = FILTER.matcher(target);
        if (kind == Kind.USES && filter.find()) {
            namespace = filter.group(1).toLowerCase(java.util.Locale.ROOT);
            target = target.substring(0, filter.start()).strip();
            if (namespace.isEmpty()) target = "";
        }
        return new RecipeQuery(kind, target, amount, page, namespace);
    }

    private static int number(String digits) {
        if (!digits.matches("[0-9]{1,9}")) return 0;
        return Integer.parseInt(digits);
    }

    public boolean held() {
        return target.matches("(?i)主手|手上|手持|手上物品|held(?: item)?|main hand");
    }

    public String error() {
        if (!namespace.isEmpty() && !namespace.equals("*") && !namespace.matches("[a-z0-9_.-]+")) {
            return tr("请使用模组 ID，例如 @create，或输入 @* 查看列表", "Use a mod ID such as @create or @* for the list.");
        }
        if (page < 1) return tr("序号从 #1 开始，例如 #2", "Use a positive number such as #2.");
        if (target.isBlank() || amount < 1 || amount > MAX_AMOUNT) {
            return kind == Kind.USES
                    ? tr("请输入 /ai local 用途 铁锭 或 /ai local 用途 主手", "Try /ai local uses iron ingot or /ai local uses held.")
                    : tr("数量范围 1–9999，例如 /ai local 材料 64 火把 或 /ai local 摆法 钻石镐",
                            "Use 1–9999 items. Try /ai local plan 64 torch or /ai local grid diamond pickaxe.");
        }
        return null;
    }

    /** Links are rebuilt from registered IDs. Never run user text or item display names. */
    public String command() {
        if (error() != null || !ID.matcher(target).matches()) return "";
        String query = switch (kind) {
            case PLAN -> tr("材料 ", "plan ") + amount + " " + target + " #" + page;
            case VIEW -> tr("图解 ", "view ") + amount + " " + target + " #" + page;
            case USES -> tr("用途 ", "uses ") + target + (namespace.isEmpty() ? "" : " @" + namespace) + " #" + page;
            case RECIPE -> tr("配方 ", "recipe ") + target;
        };
        return query.length() <= mcassistant.core.QueryEngine.MAX_QUESTION_CHARS ? "/ai local " + query : "";
    }

    public record Link(String label, RecipeQuery query) {}
}

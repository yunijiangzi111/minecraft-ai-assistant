package mcassistant.core.local;

import static mcassistant.core.Messages.tr;

import java.util.regex.Pattern;

/** Explicit, private recipe commands. A trailing #N selects a recipe or output page. */
public record RecipeQuery(Kind kind, String target, int amount, int page, String namespace) {
    public RecipeQuery(Kind kind, String target, int amount, int page) {
        this(kind, target, amount, page, "");
    }

    public enum Kind { PLAN, VIEW, STOCK, PROCESS, SUPPLY, CAPACITY, MACHINE_CAPACITY, COMPARE, JEI, JEI_USES, USES, RECIPE }
    public static final int MAX_AMOUNT = 9999;
    private static final Pattern COMMAND = Pattern.compile("(?iUs)(材料|摆法|查用途|用途|图解|缺料|工序|备料|比方案|compareplans|supplies|plan|grid|uses|view|missing|process|jei|jeiuses)(?:\\s+(.*))?");
    private static final Pattern PAGE = Pattern.compile("(?U)(?:^|\\s+)#(\\S*)$");
    private static final Pattern FILTER = Pattern.compile("(?:^|\\s+)@(\\S*)$");
    private static final String QUANTITY = "[0-9]+(?:[xX×*][0-9]+)?";
    private static final Pattern AMOUNT = Pattern.compile("(?U)(" + QUANTITY + ")\\s+(.+)");
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern CAPACITY = Pattern.compile(
            "(?iUs)(?:(?:我(?:的)?)?(?:背包里?)?(能做多少|能加工多少)个?\\s*|"
                    + "(capacity|machinecapacity)(?:\\s+|$))(.*?)[？?。！!]*");

    private static final String COUNT_AND_ITEM =
            "([0-9]++)\\s*(?:[个支根块件把张份]\\s*)?([^，,。？！!?]+?)\\s*";
    private static final String QUESTION_END =
            "(还缺什么|还缺哪些材料|还缺多少材料|缺什么材料|还差什么|材料够吗|材料够不够|"
                    + "需要什么材料|要多少材料|需要多少材料|怎么加工|如何加工|怎么量产|怎么备料|如何备料)[？?。！!]*";
    private static final Pattern CRAFT_QUESTION = Pattern.compile(
            "(?:(?:我想|我要|想要|想|要)?(?:做|制作|合成|加工)\\s*)?" + COUNT_AND_ITEM + "[，,]?\\s*" + QUESTION_END);
    private static final Pattern BATCH_QUESTION = Pattern.compile(
            "每批\\s*" + COUNT_AND_ITEM + "[，,]\\s*做\\s*([0-9]++)\\s*批\\s*" + QUESTION_END);

    /** A narrow, deterministic grammar. Never guess at stack sizes or a replacement item. */
    public static RecipeQuery natural(String text) {
        if (text.length() > 200) return null;
        String question = text.strip();
        boolean batch = question.startsWith("每批");
        var match = (batch ? BATCH_QUESTION : CRAFT_QUESTION).matcher(question);
        if (!match.matches()) return null;
        String target = match.group(2).strip();
        if (target.isEmpty() || target.startsWith("组")) return null;
        Kind kind = switch (match.group(batch ? 4 : 3)) {
            case "怎么备料", "如何备料" -> Kind.SUPPLY;
            case "怎么加工", "如何加工", "怎么量产" -> Kind.PROCESS;
            case "需要什么材料", "要多少材料", "需要多少材料" -> Kind.PLAN;
            default -> Kind.STOCK;
        };
        int amount = batch ? parseAmount(match.group(1) + "x" + match.group(3)) : number(match.group(1));
        return new RecipeQuery(kind, target, amount, 1);
    }

    /** Even if 'local' is omitted, these requests never enter public chat, the model or search. */
    public static boolean privateShortcut(String text) {
        var query = parse(text);
        return query != null && (query.kind == Kind.STOCK || query.kind == Kind.PROCESS || query.kind == Kind.SUPPLY
                || query.kind == Kind.CAPACITY || query.kind == Kind.MACHINE_CAPACITY || query.kind == Kind.COMPARE
                || query.kind == Kind.PLAN && natural(text) != null);
    }

    /** Unknown verbs fall through to existing lookups. Malformed commands stay local. */
    public static RecipeQuery parse(String text) {
        String stripped = text.strip();
        if (stripped.startsWith("查用途")) stripped = "用途 " + stripped.substring(3).strip();
        if (stripped.startsWith("比方案")) stripped = "比方案 " + stripped.substring(3).strip();
        var capacity = CAPACITY.matcher(stripped);
        if (capacity.matches()) {
            Kind kind = "能加工多少".equals(capacity.group(1)) || "machinecapacity".equalsIgnoreCase(capacity.group(2))
                    ? Kind.MACHINE_CAPACITY : Kind.CAPACITY;
            String item = capacity.group(3).strip();
            var page = PAGE.matcher(item);
            return page.find() ? new RecipeQuery(kind, item.substring(0, page.start()).strip(), 1, number(page.group(1)))
                    : new RecipeQuery(kind, item, 1, 1);
        }
        String use = UseQuestion.target(text);
        if (!use.isEmpty()) return new RecipeQuery(Kind.USES, use, 1, 1);
        var match = COMMAND.matcher(stripped);
        if (!match.matches()) return natural(text);
        String verb = match.group(1);
        String target = match.group(2) == null ? "" : match.group(2).strip();
        int page = 1;
        var suffix = PAGE.matcher(target);
        if (suffix.find()) {
            page = number(suffix.group(1));
            target = target.substring(0, suffix.start()).strip();
        }
        Kind kind = verb.equals("用途") || verb.equals("查用途") || verb.equalsIgnoreCase("uses") ? Kind.USES : Kind.PLAN;
        if (verb.equals("图解") || verb.equalsIgnoreCase("view")) kind = Kind.VIEW;
        if (verb.equals("缺料") || verb.equalsIgnoreCase("missing")) kind = Kind.STOCK;
        if (verb.equals("工序") || verb.equalsIgnoreCase("process")) kind = Kind.PROCESS;
        if (verb.equals("备料") || verb.equalsIgnoreCase("supplies")) kind = Kind.SUPPLY;
        if (verb.equals("比方案") || verb.equalsIgnoreCase("compareplans")) kind = Kind.COMPARE;
        if (verb.equalsIgnoreCase("jei")) kind = Kind.JEI;
        if (verb.equalsIgnoreCase("jeiuses")) kind = Kind.JEI_USES;
        int amount = 1;
        if (kind == Kind.VIEW || kind == Kind.STOCK || kind == Kind.PROCESS || kind == Kind.SUPPLY || kind == Kind.COMPARE
                || verb.equals("材料") || verb.equalsIgnoreCase("plan")) {
            var quantity = AMOUNT.matcher(target);
            if (quantity.matches()) {
                amount = parseAmount(quantity.group(1));
                target = quantity.group(2).strip();
            } else if (kind == Kind.PLAN || target.matches(QUANTITY)) {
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

    /** Parses a count or two factors such as 3x64, and returns 0 so error() reports invalid input. */
    private static int parseAmount(String expression) {
        String[] factors = expression.split("[xX×*]");
        if (factors.length == 1) return number(factors[0]);
        int left = number(factors[0]);
        int right = number(factors[1]);
        if (left < 1 || left > MAX_AMOUNT || right < 1 || right > MAX_AMOUNT) return 0;
        long product = (long) left * right;
        return product > MAX_AMOUNT ? 0 : (int) product;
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
        if ((kind == Kind.CAPACITY || kind == Kind.MACHINE_CAPACITY)
                && (target.isBlank() || target.matches(QUANTITY) || AMOUNT.matcher(target).matches() || amount != 1)) {
            return tr("只填物品名或 ID，例如 /ai 能做多少 火把 或 /ai 能加工多少 create:precision_mechanism",
                    "Omit the quantity. Try /ai capacity torch or /ai machinecapacity create:precision_mechanism.");
        }
        if (target.isBlank() || amount < 1 || amount > MAX_AMOUNT) {
            if (kind == Kind.COMPARE) {
                return tr("数量为 1–9999，例如 /ai 比方案 17 create:brass_ingot",
                        "Use 1–9999 items. Try /ai compareplans 17 create:brass_ingot.");
            }
            if (kind == Kind.SUPPLY) {
                return tr("数量为 1–9999，例如 /ai 备料 10 create:precision_mechanism",
                        "Use 1–9999 items. Try /ai supplies 10 create:precision_mechanism.");
            }
            if (kind == Kind.STOCK || kind == Kind.PROCESS) {
                return tr("数量为 1–9999，例如 /ai 缺料 65 火把 或 /ai 工序 17 create:brass_ingot",
                        "Use 1–9999 items. Try /ai missing 65 torch or /ai process 17 create:brass_ingot.");
            }
            if (kind == Kind.JEI || kind == Kind.JEI_USES) {
                return tr("请输入 /ai local jei 物品名 或 /ai local jeiuses 主手", "Try /ai local jei torch or /ai local jeiuses held.");
            }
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
            case STOCK -> tr("缺料 ", "missing ") + amount + " " + target + " #" + page;
            case PROCESS -> tr("工序 ", "process ") + amount + " " + target + " #" + page;
            case SUPPLY -> tr("备料 ", "supplies ") + amount + " " + target + " #" + page;
            case COMPARE -> tr("比方案 ", "compareplans ") + amount + " " + target + " #" + page;
            case CAPACITY -> tr("能做多少 ", "capacity ") + target + " #" + page;
            case MACHINE_CAPACITY -> tr("能加工多少 ", "machinecapacity ") + target + " #" + page;
            case JEI -> "jei " + target;
            case JEI_USES -> "jeiuses " + target;
            case USES -> tr("用途 ", "uses ") + target + (namespace.isEmpty() ? "" : " @" + namespace) + " #" + page;
            case RECIPE -> tr("配方 ", "recipe ") + target;
        };
        return query.length() <= mcassistant.core.QueryEngine.MAX_QUESTION_CHARS ? "/ai local " + query : "";
    }

    public record Link(String label, RecipeQuery query) {}
}

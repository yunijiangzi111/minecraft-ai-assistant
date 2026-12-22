package mcassistant.core.local;

import java.util.regex.Pattern;

/**
 * 本地数据的固定入口识别（纯 Java，方便离线测试）。
 *
 * <p>只认有限的几种说法，认不出来就交回问答分支，不做模糊猜测。
 */
public enum LocalQuestion {
    /** 「手上是什么」这类：只看主手物品本身。 */
    HELD_ITEM,
    /** 「手上物品怎么合成」这类：查主手物品作为产物的运行时配方。 */
    HELD_RECIPE,
    /** 按玩家输入的物品名或 ID 查配方。 */
    NAMED_RECIPE,
    /** 不是本地入口。 */
    NONE;

    /** 本地入口只接受短问题，长句多半是真正的提问。 */
    private static final int MAX_LOCAL_CHARS = 40;

    private static final String[] HELD_TOKENS = {"手上", "手里", "手持", "主手", "拿的", "拿着", "手中"};
    private static final String[] RECIPE_TOKENS = {"怎么合成", "如何合成", "怎样合成", "合成", "制作", "怎么做",
            "怎么获得", "如何获得", "配方", "怎么弄", "如何得到"};
    private static final Pattern RECIPE_COMMAND = Pattern.compile("配方(?:(?:\\s*[:：]\\s*|\\s+)(.*))?");
    private static final String MAKE = "(?:怎么|如何|怎样)(?:合成|制作|做)";
    private static final String END = "\\s*(?:呢|呀|啊|吗)?[？?！!。]*";
    private static final Pattern RECIPE_QUESTION = Pattern.compile(
            "(.+?)\\s*(?:" + MAKE + "|(?:有哪[些几]种?|有什么)(?:合成)?配方"
                    + "|的?(?:合成)?配方(?:是什么|是啥|有哪些|有哪几种|有什么|都有哪些)?)" + END);
    private static final Pattern MAKE_FIRST = Pattern.compile(MAKE + "\\s*(?:一个|一把|一份)?(.+?)" + END);
    private static final Pattern REQUEST_PREFIX = Pattern.compile(
            "^(?:(?:请问|请帮我查一下|帮我查一下|我想知道)\\s*[，,]?\\s*)?"
                    + "(?:(?:这个|当前|本)(?:整合包|包)(?:里面|里|中)?的?\\s*)?");

    private static final Pattern EN_HELD = Pattern.compile(
            "(?i)(?:held(?: item)?|hand|main hand|held item info|what am i holding|what item am i holding|what(?: is|'s) in my (?:main )?hand|what is this(?: item)?)");
    private static final Pattern EN_RECIPE = Pattern.compile(
            "(?i)(?:(?:show(?: me)? |what(?: is|'s) )?(?:the )?(?:crafting )?recipes?(?: for| of)?"
                    + "|how (?:do i|can i|to) (?:craft|make)|craft)(?:[ :]+(?:a |an |the )?(.+))?");
    private static final Pattern EN_SUFFIX = Pattern.compile("(?i)(.+?) (?:crafting )?recipes?");

    public static Request parse(String raw) {
        String question = raw == null ? "" : raw.strip();
        String en = question.replaceAll("\\s+", " ").replaceFirst("[?!.]+$", "").strip()
                .replaceFirst("(?i)^please ", "");
        if (EN_HELD.matcher(en).matches()) return new Request(HELD_ITEM, "");
        var english = EN_RECIPE.matcher(en);
        if (!english.matches()) english = EN_SUFFIX.matcher(en);
        if (english.matches()) {
            String target = english.group(1) == null ? "" : english.group(1).strip();
            if (target.matches("(?i)held(?: item)?|(?:my )?(?:main )?hand|my held item|this(?: item)?|it|what i(?: am|'m) holding|(?:the )?item i(?: am|'m) holding|(?:the )?item in my (?:main )?hand")) {
                return new Request(HELD_RECIPE, "");
            }
            return new Request(NAMED_RECIPE, target);
        }
        var command = RECIPE_COMMAND.matcher(question);
        if (command.matches()) {
            String target = command.group(1) == null ? "" : command.group(1).strip();
            if (target.matches("主手|手上|手持|手上物品|手里的物品")) return new Request(HELD_RECIPE, "");
            return new Request(NAMED_RECIPE, target);
        }
        LocalQuestion held = detectHeld(question);
        if (held != NONE) {
            return new Request(held, "");
        }
        String subject = REQUEST_PREFIX.matcher(question).replaceFirst("");
        var named = RECIPE_QUESTION.matcher(subject);
        if (named.matches()) {
            return new Request(NAMED_RECIPE, named.group(1).strip());
        }
        var makeFirst = MAKE_FIRST.matcher(subject);
        if (makeFirst.matches()) {
            return new Request(NAMED_RECIPE, makeFirst.group(1).strip());
        }
        return new Request(NONE, "");
    }

    public record Request(LocalQuestion kind, String target) {
    }

    private static LocalQuestion detectHeld(String question) {
        String q = normalize(question);
        if (q.isEmpty() || q.length() > MAX_LOCAL_CHARS) {
            return NONE;
        }
        boolean held = containsAny(q, HELD_TOKENS);
        boolean recipe = containsAny(q, RECIPE_TOKENS);
        if (held && recipe) {
            return HELD_RECIPE;
        }
        if (held && (q.length() <= 3 || containsAny(q, new String[]{"什么", "是啥", "看下", "看看", "查看", "识别", "信息"}))) {
            return HELD_ITEM;
        }
        if (q.equals("这是什么") || q.equals("这是什么物品") || q.equals("这是啥")) {
            return HELD_ITEM;
        }
        return NONE;
    }

    private static boolean containsAny(String text, String[] tokens) {
        for (String token : tokens) {
            if (text.contains(token)) {
                return true;
            }
        }
        return false;
    }

    /** 去掉空白与句末标点并转小写，保证「手上 物品 怎么 合成？」也能命中。 */
    static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (Character.isWhitespace(c) || c == '？' || c == '?' || c == '！' || c == '!'
                    || c == '。' || c == '.' || c == '，' || c == ',') {
                continue;
            }
            builder.append(Character.toLowerCase(c));
        }
        return builder.toString();
    }
}

package mcassistant.core.local;

import java.util.Locale;
import java.util.regex.Pattern;

/** Small, bounded grammar for the local uses browser. Never build a command out of the result. */
final class UseQuestion {
    private UseQuestion() {}

    private static final Pattern ENGLISH = Pattern.compile(
            "(?i)(?:uses? (?:for|of) (.+)|what (?:is|are) (.+) (?:used|good) for"
                    + "|what (?:can|could) (?:i|you) (?:craft|make|do|create) with (.+))");
    private static final Pattern CHINESE = Pattern.compile(
            "(.+?)(?:有什么用途|有什么用处?|有哪些用途|有哪些用处|有何用途|有何用处"
                    + "|(?:可以|能)?用来做什么|(?:可以|能)(?:做出?|做成|合成)(?:些什么|什么))");
    private static final Pattern NON_ITEM = Pattern.compile(
            "背包|库存|身上|箱子里|物品栏|多少|几个|几组|需要|怎么|如何|请帮|帮我|搜索|联网|指令|命令|模组|插件|然后|顺便"
                    + "|\\b(?:inventory|backpack|how many|please craft|command|mods?|plugin|search|then|and)\\b");

    static String target(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > 180 || raw.indexOf('\n') >= 0 || raw.indexOf('\r') >= 0)
            return "";
        String s = raw.strip().replaceFirst("(?i)^(?:(?:请问一下|请问|我想知道|想知道)[，,]?\\s*|(?:please|tell me) )", "")
                .replaceFirst("[？?！!。.]++$", "").strip();
        var english = ENGLISH.matcher(s);
        if (english.matches()) {
            for (int i = 1; i <= english.groupCount(); i++)
                if (english.group(i) != null) return clean(english.group(i));
        }
        var chinese = CHINESE.matcher(s);
        return chinese.matches() ? clean(chinese.group(1)) : "";
    }

    private static String clean(String raw) {
        String name = raw.strip();
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.matches("this(?: item)?|it|my (?:main )?hand|(?:my )?held item|(?:the )?item in my (?:main )?hand"
                + "|(?:这个|这|那个|它|(?:我)?(?:手上|手中|主手|手里)的?|当前)(?:物品|东西)?")) return "held";
        if (name.length() > 80 || NON_ITEM.matcher(lower).find()
                || lower.matches("你|我|我们|你们|ai|jei|i|you|we|me|they|he|she|\\d+.*")
                || !name.matches("[\\p{L}\\p{M}\\p{Nd} _'’.-]+|[a-z0-9_.-]+:[a-z0-9_./-]+")) return "";
        return name.replaceFirst("(?i)^the ", "").strip();
    }
}

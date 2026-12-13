package mcassistant.core;

import static mcassistant.core.Messages.tr;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** 只为当前玩家提议增加一种已知的等级。模型参数必须与玩家明确输入的值一致。 */
public record LevelProposal(Kind kind, int amount) {
    public enum Kind {
        EXPERIENCE("原版经验等级"),
        HOSTILITY("L2 基础难度");

        private final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    public static final int MAX_AMOUNT = 1000;
    private static final String PREFIX = "(?:请)?(?:(?:给|帮|为)我(?:自己)?)?(?:增加|加上|加|提升)";
    private static final String XP = "(?:原版)?经验等级";
    private static final String HOSTILITY =
            "(?:l2(?:hostility)?(?:玩家)?(?:基础)?难度|恶意(?:基础)?难度|玩家(?:基础)?难度|基础难度)(?:等级)?|恶意等级";
    private static final String KIND = XP + "|" + HOSTILITY;
    private static final Pattern ACTION = Pattern.compile(PREFIX + "(.*)");
    private static final Pattern WRITTEN_LEVEL_ACTION = Pattern.compile(
            "(?:" + KIND + ")|(?:经验|难度)(?:等级)?");
    private static final Pattern AMOUNT_FIRST = Pattern.compile(
            "(?<amount>[+\\-]?\\d+)(?:级(?:的)?)?(?<kind>" + KIND + "|(?:原版)?经验|等级)?");
    private static final Pattern KIND_FIRST = Pattern.compile(
            "(?<kind>" + KIND + ")(?<amount>[+\\-]?\\d+)级?");

    /** 空结果表示普通问答。带提示的结果只在本机澄清，不请求模型。 */
    public record Intent(LevelProposal expected, String notice) {}

    public LevelProposal {
        if (kind == null || amount < 1 || amount > MAX_AMOUNT) {
            throw new IllegalArgumentException("Invalid level proposal");
        }
    }

    public static Intent identify(String question) {
        String en = question.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").replaceFirst("[!.]$", "");
        var level = Pattern.compile("(?:please )?(?:give|add)(?: me)? ([+-]?[0-9]+) (xp|experience|l2 (?:base )?difficulty|l2 hostility) levels?(?: to me)?").matcher(en);
        if (level.matches()) {
            try {
                Kind kind = level.group(2).startsWith("l2") ? Kind.HOSTILITY : Kind.EXPERIENCE;
                return new Intent(new LevelProposal(kind, Integer.parseInt(level.group(1))), null);
            } catch (IllegalArgumentException error) {
                return clarification();
            }
        }
        if (en.matches("(?:please )?(?:give|add)(?: me)? .*levels?(?: to me)?") && !en.endsWith("?")) return clarification();
        String text = Normalizer.normalize(question, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", "").replaceAll("[。!]+$", "");
        if (text.endsWith("?") || text.contains("怎么") || text.contains("如何")) {
            return null;
        }
        var action = ACTION.matcher(text);
        if (!action.matches()) {
            // 同一句里明确出现另一项等级修改时，不能只执行时间或天气那部分。
            return action.find() && WRITTEN_LEVEL_ACTION.matcher(action.group(1)).find()
                    ? clarification() : null;
        }
        if (!text.matches(".*(?:经验|难度|恶意|等级|[0-9]级).*")) {
            return null;
        }

        String target = action.group(1);
        var parts = AMOUNT_FIRST.matcher(target);
        if (!parts.matches()) {
            parts = KIND_FIRST.matcher(target);
            if (!parts.matches()) {
                return clarification();
            }
        }
        String name = parts.group("kind");
        if (name == null || name.equals("等级")
                || (name.endsWith("经验") && !target.contains("级"))) {
            return clarification();
        }

        try {
            int value = Integer.parseInt(parts.group("amount"));
            Kind kind = name.contains("经验") ? Kind.EXPERIENCE : Kind.HOSTILITY;
            return new Intent(new LevelProposal(kind, value), null);
        } catch (IllegalArgumentException e) {
            return new Intent(null, tr("每次请输入 1 到 ", "Enter an integer between 1 and ") + MAX_AMOUNT + tr(" 之间的整数等级", " levels."));
        }
    }

    private static Intent clarification() {
        return new Intent(null, tr("请明确要给自己增加哪一种等级和数量，例如「给我加 1 级经验等级」或「给我加 1 级 L2 基础难度」", "Specify the level type and amount, e.g. add 1 XP level or add 1 L2 difficulty level."));
    }

    public String description() {
        return tr("给当前玩家增加 ", "Add ") + amount + tr(" 级", " ") + tr(kind.label, kind == Kind.EXPERIENCE ? "XP level(s)" : "L2 difficulty level(s)");
    }

    public String command() {
        return switch (kind) {
            case EXPERIENCE -> "experience add @s " + amount + " levels";
            case HOSTILITY -> "hostility player @s difficulty base add " + amount;
        };
    }
}

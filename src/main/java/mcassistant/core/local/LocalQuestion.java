package mcassistant.core.local;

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
    /** 不是本地入口。 */
    NONE;

    /** 本地入口只接受短问题，长句多半是真正的提问。 */
    private static final int MAX_LOCAL_CHARS = 40;

    private static final String[] HELD_TOKENS = {"手上", "手里", "手持", "主手", "拿的", "拿着", "手中"};
    private static final String[] RECIPE_TOKENS = {"怎么合成", "如何合成", "怎样合成", "合成", "制作", "怎么做",
            "怎么获得", "如何获得", "配方", "怎么弄", "如何得到"};

    public static LocalQuestion detect(String question) {
        String q = normalize(question);
        if (q.isEmpty() || q.length() > MAX_LOCAL_CHARS) {
            return NONE;
        }
        boolean held = containsAny(q, HELD_TOKENS);
        boolean recipe = containsAny(q, RECIPE_TOKENS);
        if (held && recipe) {
            return HELD_RECIPE;
        }
        if (held) {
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

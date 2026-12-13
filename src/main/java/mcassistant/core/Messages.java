package mcassistant.core;

/** Resolve text when displayed, including after an in-game language change. */
public final class Messages {
    private static volatile boolean english;

    private Messages() {}

    public static void setLanguage(String code) {
        english = code != null && !code.startsWith("zh_");
    }

    public static boolean english() {
        return english;
    }

    public static String tr(String chinese, String englishText) {
        return english ? englishText : chinese;
    }
}

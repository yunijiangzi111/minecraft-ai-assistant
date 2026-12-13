package mcassistant.core;

import java.util.regex.Pattern;

/** /ds 玩家操作的口语前缀和要塞目的地。 */
public final class CommandRequest {
    private static final Pattern STRONGHOLD = Pattern.compile(
            "(?:(?:把我|将我|帮我)?(?:传送|传松|传|tp)我?(?:到|去)?|(?:带我|送我|让我)?(?:到|去|前往))"
                    + "(?:最近的?)?(?:末地)?要塞",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern QUESTION = Pattern.compile("怎么|怎样|如何|为什么|为何|会不会|是什么|[吗么？?]");

    private CommandRequest() {}

    public static String imperative(String question) {
        String text = question.strip().replaceFirst("[。！!]+$", "").strip();
        if (QUESTION.matcher(text).find()) return "";
        return text.replaceFirst("^(?:请帮我|麻烦帮我|请|帮我)\\s*", "");
    }

    public static boolean toStronghold(String request) {
        return STRONGHOLD.matcher(request.replace(" ", "")).matches();
    }
}

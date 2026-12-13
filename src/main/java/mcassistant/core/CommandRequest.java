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

    private static final Pattern EXPLICIT = Pattern.compile("(?i)(?:执行|run|execute)\\s+/(.+)");
    private static final Pattern GIVE = Pattern.compile(
            "(?i)give me (?:(\\d+|an?) )?([a-z][a-z0-9_:.\\-/]*(?: [a-z][a-z0-9_\\-]*)*?)(?: (\\d+))?");

    public static String explicit(String raw) {
        var match = EXPLICIT.matcher(raw.strip());
        return match.matches() ? match.group(1).strip() : null;
    }

    public static String imperative(String question) {
        String text = question.strip().replaceFirst("[。！!]+$", "").strip();
        if (QUESTION.matcher(text).find()) return "";
        text = text.replaceFirst("(?i)^please\\s+", "").replaceAll("\\s+", " ");
        if (text.matches("(?i)^(?:how|what|where|why|when|can|could|would|should|is|do|does|don’t|don't|never) .*")) return "";
        if (text.matches("(?i)give me (?:.* (?:and|or|then) .*|(?:some |an? )?(?:example|explanation|advice|list|guide|summary|recipe|tips?)(?: .*)?)")) return "";
        if (text.matches("(?i)(?:teleport|tp)(?: me)? to [~0-9. -]+")) {
            return "tp " + text.replaceFirst("(?i)^(?:teleport|tp)(?: me)? to ", "");
        }
        var give = GIVE.matcher(text);
        if (give.matches()) {
            String amount = give.group(1) != null ? give.group(1) : give.group(3);
            if (give.group(1) != null && give.group(3) != null) return "";
            return "give " + give.group(2).replace(' ', '_')
                    + (amount == null || amount.matches("(?i)an?") ? "" : " " + amount);
        }
        if (text.matches("(?i)(?:switch|set|change)(?: my| the)? game ?mode (?:to )?(?:creative|survival|adventure|spectator)")) {
            return "gamemode " + text.substring(text.lastIndexOf(' ') + 1);
        }
        return text.replaceFirst("^(?:请帮我|麻烦帮我|请|帮我)\\s*", "");
    }

    public static boolean toStronghold(String request) {
        return request.matches("(?i)(?:teleport|tp|take|send)(?: me)? to (?:the |a )?(?:nearest |closest )?(?:end )?stronghold")
                || STRONGHOLD.matcher(request.replace(" ", "")).matches();
    }
}

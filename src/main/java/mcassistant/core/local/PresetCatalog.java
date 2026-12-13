package mcassistant.core.local;

import java.util.List;

/**
 * 第一版本地预设白名单：只收「明确、参数齐全、命令形状固定」的低风险请求。
 *
 * <p>识别不出来、缺参数、或者其实是「怎么改」这类提问，一律返回 {@code null} 交给问答分支，
 * 不做模糊匹配，也不让模型回复来创建操作。
 */
public final class PresetCatalog {

    /**
     * 一条可执行的白名单预设。
     *
     * @param id      稳定标识，用于测试与诊断
     * @param command 实际发往服务器的命令（不带前导斜杠）
     * @param label   预览里给玩家看的中文说明
     */
    public record PresetAction(String id, String command, String label) {
        @Override
        public String label() {
            return mcassistant.core.Messages.tr(label, command);
        }
    }

    /** 预设只接受简短祈使句；长句可能是多步请求，留给问答分支。 */
    private static final int MAX_PRESET_CHARS = 40;

    private static final List<PresetAction> ACTIONS = List.of(
            new PresetAction("time-day", "time set day", "把时间改成白天"),
            new PresetAction("time-noon", "time set noon", "把时间改成正午"),
            new PresetAction("time-night", "time set night", "把时间改成夜晚"),
            new PresetAction("time-midnight", "time set midnight", "把时间改成午夜"),
            new PresetAction("weather-clear", "weather clear", "把天气改成晴天"),
            new PresetAction("weather-rain", "weather rain", "把天气改成下雨"),
            new PresetAction("weather-thunder", "weather thunder", "把天气改成雷雨"));

    /** 出现这些词说明玩家在问「怎么做」，应留在问答分支。 */
    private static final String[] QUESTION_TOKENS = {"怎么", "如何", "怎样", "为什么", "为何", "能不能", "可以吗",
            "是否", "会不会", "有什么用", "什么用"};

    /** 只认祈使句的动词，避免把陈述句当成操作请求。 */
    private static final String[] IMPERATIVE_TOKENS = {"改成", "调成", "变成", "设为", "设置成", "切换到", "换到", "弄成"};

    private PresetCatalog() {
    }

    public static PresetAction match(String question) {
        if (question != null) {
            String text = question.strip().toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", " ")
                    .replaceFirst("^please ", "").replaceFirst("[!.]$", "");
            for (PresetAction action : ACTIONS) {
                String type = action.id().split("-")[0];
                String value = action.id().split("-")[1];
                if (text.matches("(?:set (?:the )?" + type + " (?:to )?|make it )" + value)
                        || text.equals(action.command()) || text.equals(type + " " + value)
                        || (action.id().equals("weather-clear") && text.matches("clear (?:the )?weather|stop (?:the )?rain"))) {
                    return action;
                }
            }
        }
        String q = LocalQuestion.normalize(question);
        if (q.isEmpty() || q.length() > MAX_PRESET_CHARS) {
            return null;
        }
        for (String token : QUESTION_TOKENS) {
            if (q.contains(token)) {
                return null;
            }
        }
        boolean imperative = false;
        for (String token : IMPERATIVE_TOKENS) {
            if (q.contains(token)) {
                imperative = true;
                break;
            }
        }
        if (!imperative) {
            return null;
        }
        PresetAction matched = null;
        for (PresetAction action : ACTIONS) {
            if (matchesTarget(q, action.id())) {
                if (matched != null) {
                    // 同时命中两条（例如「时间改成白天天气改成晴天」）→ 不做猜测
                    return null;
                }
                matched = action;
            }
        }
        return matched;
    }

    private static boolean matchesTarget(String q, String id) {
        return switch (id) {
            case "time-day" -> containsAny(q, "白天", "早上", "早晨", "清晨") && mentionsTime(q);
            case "time-noon" -> containsAny(q, "正午", "中午") && mentionsTime(q);
            case "time-night" -> containsAny(q, "夜晚", "晚上", "黑夜", "天黑") && mentionsTime(q);
            case "time-midnight" -> containsAny(q, "午夜", "半夜", "零点") && mentionsTime(q);
            case "weather-clear" -> containsAny(q, "晴天", "晴朗", "放晴", "雨停") && mentionsWeather(q);
            case "weather-rain" -> containsAny(q, "下雨", "雨天", "降雨") && mentionsWeather(q);
            case "weather-thunder" -> containsAny(q, "雷雨", "打雷", "雷暴", "雷阵雨") && mentionsWeather(q);
            default -> false;
        };
    }

    private static boolean mentionsTime(String q) {
        return q.contains("时间") || q.contains("白天") || q.contains("天色") || q.contains("时刻");
    }

    private static boolean mentionsWeather(String q) {
        return q.contains("天气") || q.contains("下雨") || q.contains("晴天") || q.contains("雷");
    }

    private static boolean containsAny(String text, String... tokens) {
        for (String token : tokens) {
            if (text.contains(token)) {
                return true;
            }
        }
        return false;
    }
}

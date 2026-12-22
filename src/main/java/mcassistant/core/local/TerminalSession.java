package mcassistant.core.local;

import mcassistant.core.ChatText;
import mcassistant.core.Redactor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Owned by one local connection. No inventories, keys, worlds, files or game objects are retained. */
public final class TerminalSession {
    public record Plan(RecipeQuery query, int confidence) {}
    public record Exchange(String question, String answer, boolean recommendation) {}
    public record Point(String dimension, int x, int y, int z) {}
    private final List<Plan> plans = new ArrayList<>();
    private final List<Exchange> history = new ArrayList<>();
    private final List<Point> points = new ArrayList<>();

    public void remember(RecipeQuery query, int confidence) {
        if (query == null || query.command().isEmpty()) return;
        if (query.kind() != RecipeQuery.Kind.SUPPLY) confidence = 95;
        if (confidence != 90 && confidence != 95 && confidence != 99) return;
        switch (query.kind()) {
            case RECIPE, JEI, JEI_USES, USES -> { return; }
            default -> { }
        }
        add(plans, new Plan(query, confidence), 24);
    }

    public void record(String question, String answer) {
        if (question == null || question.isBlank() || answer == null || answer.isBlank()
                || Redactor.hasSensitive(question, null) || Redactor.hasSensitive(answer, null)) return;
        String lower = question.toLowerCase(Locale.ROOT);
        boolean suggested = lower.contains("方案") || lower.contains("搭配") || lower.contains("推荐")
                || lower.contains("recommend") || lower.contains("suggest") || lower.contains("plan ");
        add(history, new Exchange(limit(ChatText.flatten(question), 180), limit(answer, 2000), suggested), 32);
    }

    public void mark(Point point) { add(points, point, 12); }

    private static String limit(String value, int max) {
        return value.codePointCount(0, value.length()) <= max ? value : value.substring(0, value.offsetByCodePoints(0, max)) + "…";
    }

    private static <T> void add(List<T> list, T entry, int max) {
        list.remove(entry);
        list.addFirst(entry);
        if (list.size() > max) list.removeLast();
    }

    public List<Plan> plans() { return List.copyOf(plans); }
    public List<Exchange> history() { return List.copyOf(history); }
    public List<Point> points() { return List.copyOf(points); }
    public void clearHistory() { history.clear(); }
    public void clearPlans() { plans.clear(); }
    public void clearPoints() { points.clear(); }
    public void clear() { clearPlans(); clearHistory(); clearPoints(); }
}

package mcassistant.core.local;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One crafting step. A null slot is empty. Width zero means shapeless. */
public record CraftPlan<T>(int crafts, long produced, List<Material<T>> materials, List<String> rows) {
    public record Material<T>(char symbol, T ingredient, int required) {}

    public static <T> CraftPlan<T> calculate(int requested, int yield, int width, List<T> slots) {
        if (requested < 1 || requested > RecipeQuery.MAX_AMOUNT || yield < 1 || width < 0 || width > 3
                || slots.isEmpty() || slots.size() > 9
                || (width > 0 && (slots.size() % width != 0 || slots.size() / width > 3))) {
            throw new IllegalArgumentException("Invalid crafting dimensions or count");
        }
        int crafts = 1 + (requested - 1) / yield;
        Map<T, Material<T>> groups = new LinkedHashMap<>();
        List<String> rows = new ArrayList<>();
        StringBuilder row = new StringBuilder();
        for (int i = 0; i < slots.size(); i++) {
            T input = slots.get(i);
            char symbol = '-';
            if (input != null) {
                Material<T> prior = groups.get(input);
                symbol = prior == null ? (char) ('A' + groups.size()) : prior.symbol();
                groups.put(input, new Material<>(symbol, input, crafts + (prior == null ? 0 : prior.required())));
            }
            if (width > 0) {
                row.append('[').append(symbol).append(']');
                if ((i + 1) % width == 0) {
                    rows.add(row.toString());
                    row.setLength(0);
                }
            }
        }
        if (groups.isEmpty()) throw new IllegalArgumentException("No readable ingredients");
        return new CraftPlan<>(crafts, (long) crafts * yield, List.copyOf(groups.values()), List.copyOf(rows));
    }
}

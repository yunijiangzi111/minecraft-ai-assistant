package mcassistant.core.local;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Conservative physical-key check. Never reassign another mod's action. */
public final class ShortcutCheck {
    public static final String DRAFT = "/ai ";
    public record Binding(String action, String key) {}
    public record Result(List<String> conflicts, String suggestion) {
        public boolean blocked() { return !conflicts.isEmpty(); }
    }

    private static final List<String> CANDIDATES = List.of("period", "r", "comma", "n", "semicolon",
            "backslash", "apostrophe", "minus", "equal", "left.bracket", "right.bracket", "0", "o",
            "v", "j", "u", "i", "p", "k", "l", "h", "b", "m", "g", "y", "z", "x", "c", "f");
    private ShortcutCheck() {}

    public static Result inspect(String own, String key, List<Binding> bindings) {
        if (key == null || key.isBlank() || key.equals("key.keyboard.unknown")) return new Result(List.of(), "");
        Set<String> conflicts = new LinkedHashSet<>();
        Set<String> used = new HashSet<>();
        for (var binding : bindings) {
            used.add(binding.key());
            if (key.equals(binding.key()) && !own.equals(binding.action())) conflicts.add(binding.action());
        }
        String free = conflicts.isEmpty() ? "" : CANDIDATES.stream().map(name -> "key.keyboard." + name)
                .filter(candidate -> !used.contains(candidate)).findFirst().orElse("");
        return new Result(List.copyOf(conflicts), free);
    }
}

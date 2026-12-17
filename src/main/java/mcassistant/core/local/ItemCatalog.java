package mcassistant.core.local;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Language-specific registry names, sorted once. Search never looks at player inventory. */
public final class ItemCatalog {
    public record Entry(String id, String name) {}
    private record Key(Entry item, String name, String path) {}
    private final List<Key> keys;

    public ItemCatalog(List<Entry> items) {
        keys = items.stream().sorted(Comparator.comparing(Entry::id)).map(item -> new Key(item,
                item.name().toLowerCase(Locale.ROOT), item.id().substring(item.id().indexOf(':') + 1).replace('_', ' ')))
                .toList();
    }

    public List<Entry> find(String raw) {
        String term = raw.strip().toLowerCase(Locale.ROOT);
        List<Entry> exact = new ArrayList<>();
        List<Entry> starts = new ArrayList<>();
        List<Entry> other = new ArrayList<>();
        for (var key : keys) {
            String id = key.item().id();
            if (key.name().equals(term) || id.equals(term) || key.path().equals(term)) {
                exact.add(key.item());
            } else if (key.name().startsWith(term) || id.startsWith(term) || key.path().startsWith(term)) {
                starts.add(key.item());
            } else if (key.name().contains(term) || id.contains(term) || key.path().contains(term)) {
                other.add(key.item());
            }
        }
        exact.addAll(starts);
        exact.addAll(other);
        return exact;
    }
}

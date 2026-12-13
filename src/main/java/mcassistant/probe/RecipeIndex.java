package mcassistant.probe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** 客户端线程按需创建索引，只对查询过的产物排序。 */
final class RecipeIndex<K, V> {
    private final Comparator<V> order;
    private Object connection;
    private Object manager;
    private Map<K, List<V>> groups;
    private final Map<K, List<V>> sorted = new HashMap<>();

    RecipeIndex(Comparator<V> order) {
        this.order = order;
    }

    List<V> lookup(Object connection, Object manager, K target, Consumer<BiConsumer<K, V>> scan) {
        if (groups == null || this.connection != connection || this.manager != manager) {
            clear();
            Map<K, List<V>> next = new HashMap<>();
            scan.accept((key, value) -> next.computeIfAbsent(key, ignored -> new ArrayList<>()).add(value));
            groups = next;
            this.connection = connection;
            this.manager = manager;
        }
        List<V> matches = groups.get(target);
        if (matches == null) {
            return List.of();
        }
        return sorted.computeIfAbsent(target, ignored -> matches.stream().sorted(order).toList());
    }

    void clear() {
        groups = null;
        sorted.clear();
        connection = null;
        manager = null;
    }
}

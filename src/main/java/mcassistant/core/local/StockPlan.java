package mcassistant.core.local;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.ToIntFunction;

/** Allocate the same physical stack at most once, even when ingredient tags overlap. */
public record StockPlan(int readyCrafts, List<Integer> missing) {
    public StockPlan {
        missing = List.copyOf(missing);
    }

    public static <T, S> StockPlan calculate(CraftPlan<T> plan, List<S> stacks,
                                             ToIntFunction<S> count, BiPredicate<T, S> accepts) {
        int rows = plan.materials().size(), sink = stacks.size() + rows + 1;
        int[][] capacity = new int[sink + 1][sink + 1];
        for (int i = 0; i < stacks.size(); i++) {
            S stack = stacks.get(i);
            int size = count.applyAsInt(stack);
            if (size <= 0) continue;
            capacity[0][i + 1] = size;
            for (int j = 0; j < rows; j++) {
                var material = plan.materials().get(j);
                if (accepts.test(material.ingredient(), stack)) {
                    capacity[i + 1][sink - rows + j] = Math.min(size, material.required());
                }
            }
        }
        // First find how many complete batches fit. Keep their allocation feasible when
        // filling the remaining demand, so the shopping list never sacrifices a ready batch.
        int low = 0, high = plan.crafts();
        while (low < high) {
            int mid = low + (high - low + 1) / 2;
            int[][] trial = Arrays.stream(capacity).map(int[]::clone).toArray(int[][]::new);
            supply(trial, plan, mid);
            if (shortage(trial, rows).stream().allMatch(n -> n == 0)) low = mid;
            else high = mid - 1;
        }
        if (low > 0) supply(capacity, plan, low);
        if (low < plan.crafts()) supply(capacity, plan, plan.crafts() - low);
        return new StockPlan(low, shortage(capacity, rows));
    }

    private static List<Integer> shortage(int[][] graph, int rows) {
        int sink = graph.length - 1;
        List<Integer> result = new ArrayList<>(rows);
        for (int i = sink - rows; i < sink; i++) result.add(graph[i][sink]);
        return result;
    }

    // Small bounded bipartite network (36 slots, at most 9 distinct demands).
    // Reverse edges let a substitute free a stack needed by a more specific ingredient.
    private static void supply(int[][] graph, CraftPlan<?> plan, int batches) {
        int sink = graph.length - 1, rows = plan.materials().size();
        for (int j = 0; j < rows; j++) {
            graph[sink - rows + j][sink] += plan.materials().get(j).required() / plan.crafts() * batches;
        }
        int[] parent = new int[graph.length], queue = new int[graph.length];
        while (true) {
            Arrays.fill(parent, -1);
            parent[0] = 0;
            int tail = 1;
            for (int head = 0; head < tail && parent[sink] == -1; head++) {
                int u = queue[head];
                for (int v = 1; v <= sink; v++) {
                    if (parent[v] == -1 && graph[u][v] > 0) {
                        parent[v] = u;
                        queue[tail++] = v;
                    }
                }
            }
            if (parent[sink] == -1) return;
            int step = Integer.MAX_VALUE;
            for (int v = sink; v != 0; v = parent[v]) step = Math.min(step, graph[parent[v]][v]);
            for (int v = sink; v != 0; v = parent[v]) {
                graph[parent[v]][v] -= step;
                graph[v][parent[v]] += step;
            }
        }
    }
}

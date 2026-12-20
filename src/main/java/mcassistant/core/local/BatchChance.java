package mcassistant.core.local;

/** Smallest whole batch count meeting a binomial lower-tail target. No sampling on the render thread. */
public final class BatchChance {
    private static final int LIMIT = 1_000_000;

    private BatchChance() {}

    public record Estimate(int batches, double probability) {}

    /** Maximum successful rolls supported at this confidence. Cap the search, never sample. */
    public static int supported(int batches, int rolls, double chance, int percent) {
        if (batches < 0 || batches > LIMIT || rolls < 1 || !(chance > 0 && chance <= 1)
                || percent < 90 || percent > 99) throw new IllegalArgumentException("Invalid batch count or odds");
        long trials = (long) batches * rolls;
        int low = 0, high = (int) Math.min(trials, RecipeQuery.MAX_AMOUNT);
        if (chance == 1) return high;
        double allowed = (100 - percent) / 100.0;
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            if (shortfall(trials, mid, chance) <= allowed + 1e-14) low = mid;
            else high = mid - 1;
        }
        return low;
    }

    public static Estimate estimate(int successes, int rolls, double chance, int percent) {
        if (successes < 1 || successes > RecipeQuery.MAX_AMOUNT || rolls < 1
                || !(chance > 0 && chance <= 1) || percent < 90 || percent > 99)
            throw new IllegalArgumentException("Invalid yield or probability");
        int min = Math.ceilDiv(successes, rolls);
        if (chance == 1) return new Estimate(min, 1);
        int low = min - 1, high = min;
        double allowed = (100 - percent) / 100.0;
        while (shortfall((long) high * rolls, successes, chance) > allowed + 1e-14) {
            if (high == LIMIT) throw new TooManyAttempts();
            low = high;
            high = Math.min(LIMIT, high * 2);
        }
        while (high - low > 1) {
            int mid = (high + low) >>> 1;
            if (shortfall((long) mid * rolls, successes, chance) <= allowed + 1e-14) high = mid;
            else low = mid;
        }
        return new Estimate(high, 1 - shortfall((long) high * rolls, successes, chance));
    }

    // If k-1 is at least the mean it is at or above a median, so the target cannot reach 90%.
    // Otherwise start at k-1 in log space and walk down the decreasing tail. Starting at zero
    // would underflow for large targets, even when the entire tail is significant.
    private static double shortfall(long n, int k, double p) {
        int last = k - 1;
        if (n * p <= last) return 1;
        double log = (n - last) * Math.log1p(-p);
        for (int i = 1; i <= last; i++) log += Math.log((n - i + 1) * p / i);
        double term = Math.exp(log), sum = term;
        for (int i = last; i > 0 && term > sum * 1e-16; i--) {
            term *= i * (1 - p) / ((n - i + 1) * p);
            sum += term;
        }
        return sum;
    }

    public static final class TooManyAttempts extends IllegalArgumentException {}
}

package mcassistant.probe;

/** 极简断言收集器：不依赖任何测试框架，直接打印结果并统计失败数。 */
public final class Checks {
    private int failures;
    private int total;

    public void isTrue(boolean condition, String name) {
        total++;
        if (!condition) {
            failures++;
            System.out.println("FAIL  " + name);
        }
    }

    public void equal(Object expected, Object actual, String name) {
        total++;
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (!ok) {
            failures++;
            System.out.println("FAIL  " + name + "  期望=[" + expected + "] 实际=[" + actual + "]");
        }
    }

    public void contains(String haystack, String needle, String name) {
        total++;
        if (haystack == null || !haystack.contains(needle)) {
            failures++;
            System.out.println("FAIL  " + name + "  未包含 [" + needle + "]");
        }
    }

    public void notContains(String haystack, String needle, String name) {
        total++;
        if (haystack != null && haystack.contains(needle)) {
            failures++;
            System.out.println("FAIL  " + name + "  不应包含 [" + needle + "]");
        }
    }

    public int failures() {
        return failures;
    }

    public int total() {
        return total;
    }
}

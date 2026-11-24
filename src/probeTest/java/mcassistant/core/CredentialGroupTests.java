package mcassistant.core;

import mcassistant.probe.Checks;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** 凭据存储：内存兜底、目标名区分、Windows 凭据管理器读写删、跨进程读取。 */
public final class CredentialGroupTests {
    private static final String SECRET = "sk-credtest123456";

    private CredentialGroupTests() {
    }

    public static void run(Checks checks) throws Exception {
        memory(checks);
        fallback(checks);
        targetNames(checks);
        windows(checks);
        crossProcess(checks);
    }

    private static void memory(Checks checks) {
        MemoryCredentialStore store = new MemoryCredentialStore();
        checks.isTrue(store.read("t") == null, "内存存储初始应为空");
        checks.isTrue(store.write("t", SECRET), "内存存储应可写入");
        checks.equal(SECRET, store.read("t"), "内存存储应可读回");
        checks.isTrue(store.delete("t"), "内存存储应可删除");
        checks.isTrue(store.read("t") == null, "内存存储删除后应读不到");
    }

    private static void fallback(Checks checks) {
        CredentialStore failing = new CredentialStore() {
            @Override
            public String read(String target) {
                return null;
            }

            @Override
            public boolean write(String target, String secret) {
                return false;
            }

            @Override
            public boolean delete(String target) {
                return false;
            }
        };
        CredentialManager manager = new CredentialManager(failing);
        checks.isTrue(!manager.write("t", SECRET), "系统凭据不可用时应返回失败并退回内存");
        checks.equal(SECRET, manager.read("t"), "退回内存后仍应能在本次运行读取");
        checks.contains(manager.notice(), "仅在本次运行", "退回内存时应给出提示");

        CredentialManager healthy = new CredentialManager(new MemoryCredentialStore());
        checks.isTrue(healthy.write("t", SECRET), "正常存储应写入成功");
        checks.equal("", healthy.notice(), "正常存储不应有提示");
        checks.isTrue(healthy.delete("t"), "正常存储应可删除");
        checks.isTrue(healthy.read("t") == null, "正常存储删除后应读不到");
    }

    private static void targetNames(Checks checks) {
        Path a = Path.of("D:/实例A");
        Path b = Path.of("D:/实例B");
        String shared = "https://api.example.com/v1/chat";
        String other = "https://api.other.example/v1/chat";

        String ta = CredentialManager.targetFor(a, shared);
        checks.isTrue(ta.startsWith(CredentialManager.TARGET_PREFIX), "目标名应带固定前缀");
        checks.equal(ta, CredentialManager.targetFor(a, shared), "同实例同端点应得到相同目标名");
        checks.isTrue(!ta.equals(CredentialManager.targetFor(a, other)), "端点不同应有不同目标名");
        checks.isTrue(!ta.equals(CredentialManager.targetFor(b, shared)), "实例不同应有不同目标名");
        checks.isTrue(!ta.contains("实例A"), "目标名不应包含实例路径");
        checks.isTrue(!ta.contains("api.example.com"), "目标名不应包含端点原文");
    }

    private static void windows(Checks checks) {
        WindowsCredentialStore store = WindowsCredentialStore.tryCreate();
        checks.isTrue(store != null, "本机应能使用 Windows 凭据管理器");
        if (store == null) {
            return;
        }
        String target = CredentialManager.TARGET_PREFIX + "selftest-" + System.nanoTime();
        checks.isTrue(store.read(target) == null, "新目标名初始应读不到");
        checks.isTrue(store.write(target, SECRET), "应能写入 Windows 凭据");
        checks.equal(SECRET, store.read(target), "应能读回刚写入的凭据");
        checks.isTrue(store.delete(target), "应能删除 Windows 凭据");
        checks.isTrue(store.read(target) == null, "删除后应读不到");
        checks.isTrue(store.delete(target), "重复删除应视为成功");
    }

    private static void crossProcess(Checks checks) throws Exception {
        WindowsCredentialStore store = WindowsCredentialStore.tryCreate();
        if (store == null) {
            checks.isTrue(false, "跨进程读取需要 Windows 凭据管理器");
            return;
        }
        String target = CredentialManager.TARGET_PREFIX + "cross-" + System.nanoTime();
        checks.isTrue(store.write(target, SECRET), "跨进程测试前应能写入凭据");
        try {
            ChildResult alive = runProbe(target);
            checks.equal(0, alive.exitCode, "新进程应能读到已保存的凭据（输出：" + alive.output + "）");
            checks.contains(alive.output, "OK", "新进程应报告读取成功");
        } finally {
            store.delete(target);
        }
        ChildResult gone = runProbe(target);
        checks.isTrue(gone.exitCode != 0, "删除后新进程应读不到凭据");
        checks.contains(gone.output, "MISSING", "删除后新进程应报告缺失");
    }

    private static ChildResult runProbe(String target) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java.exe").toString();
        List<String> command = new ArrayList<>();
        command.add(java);
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add("mcassistant.core.CredentialReadProbe");
        command.add(target);
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            return new ChildResult(-1, output + " (超时)");
        }
        return new ChildResult(process.exitValue(), output);
    }

    private record ChildResult(int exitCode, String output) {
    }
}

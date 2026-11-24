package mcassistant.core;

/** 子进程入口：模拟「重启后读取凭据」。成功时退出码 0 并输出 OK。 */
public final class CredentialReadProbe {
    private CredentialReadProbe() {
    }

    public static void main(String[] args) {
        if (args.length < 1 || args[0].isBlank()) {
            System.out.println("MISSING");
            System.exit(2);
        }
        CredentialStore store = WindowsCredentialStore.tryCreate();
        if (store == null) {
            System.out.println("NO_STORE");
            System.exit(3);
        }
        String value = store.read(args[0]);
        if (value == null || value.isEmpty()) {
            System.out.println("MISSING");
            System.exit(1);
        }
        System.out.println("OK");
    }
}

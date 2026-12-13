package mcassistant.core;

import static mcassistant.core.Messages.tr;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 凭据引用与读写：按「本实例目录 + 完整端点」生成目标名，密钥只进系统凭据管理器。
 * 系统凭据库不可用或保存失败时回落到进程内存储，并给出明确提示。
 */
public final class CredentialManager {
    public static final String TARGET_PREFIX = "mcassistant_probe/";

    private final CredentialStore persistent;
    private final MemoryCredentialStore memory = new MemoryCredentialStore();
    private final Map<String, String> cache = new ConcurrentHashMap<>();
    private boolean temporary;

    public CredentialManager() {
        this(WindowsCredentialStore.tryCreate());
    }

    CredentialManager(CredentialStore persistent) {
        this.persistent = persistent;
    }

    /** 目标名只含不可逆短哈希，不含实例路径原文，也不含端点原文。 */
    public static String targetFor(Path gameDir, String endpoint) {
        String instance = gameDir == null ? "" : gameDir.toAbsolutePath().normalize().toString()
                .replace('\\', '/').toLowerCase(Locale.ROOT);
        String key = instance + "\n" + (endpoint == null ? "" : endpoint.strip());
        return TARGET_PREFIX + Hashes.shortHash(key, 16);
    }

    public boolean hasPersistentStore() {
        return persistent != null;
    }

    /** 最近一次保存失败的提示；成功或尚未保存时为空串。 */
    public String notice() {
        return !temporary ? "" : tr("Windows 凭据管理器不可用，API Key 仅在本次运行内有效",
                "Credential storage unavailable. The key will last only for this session.");
    }

    public String read(String target) {
        if (target == null || target.isBlank()) {
            return null;
        }
        String cached = cache.get(target);
        if (cached != null) {
            return cached;
        }
        if (persistent != null) {
            String stored = persistent.read(target);
            if (stored != null && !stored.isEmpty()) {
                cache.put(target, stored);
                return stored;
            }
        }
        return memory.read(target);
    }

    /** 返回是否写入了系统凭据管理器；失败时退回内存存储并设置提示。 */
    public boolean write(String target, String secret) {
        if (target == null || target.isBlank() || secret == null || secret.isEmpty()) {
            return false;
        }
        cache.put(target, secret);
        if (persistent != null && persistent.write(target, secret)) {
            temporary = false;
            return true;
        }
        memory.write(target, secret);
        temporary = true;
        return false;
    }

    public boolean delete(String target) {
        if (target == null || target.isBlank()) {
            return false;
        }
        cache.remove(target);
        boolean ok = true;
        if (persistent != null && !persistent.delete(target)) {
            ok = false;
        }
        memory.delete(target);
        if (ok) {
            temporary = false;
        }
        return ok;
    }

}

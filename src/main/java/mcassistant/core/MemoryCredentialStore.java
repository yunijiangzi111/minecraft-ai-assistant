package mcassistant.core;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 进程内凭据存储：只在系统凭据库不可用或保存失败时兜底，退出即失效。 */
public final class MemoryCredentialStore implements CredentialStore {
    private final Map<String, String> values = new ConcurrentHashMap<>();

    @Override
    public String read(String target) {
        return values.get(target);
    }

    @Override
    public boolean write(String target, String secret) {
        if (secret == null || secret.isEmpty()) {
            values.remove(target);
            return true;
        }
        values.put(target, secret);
        return true;
    }

    @Override
    public boolean delete(String target) {
        values.remove(target);
        return true;
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }
}

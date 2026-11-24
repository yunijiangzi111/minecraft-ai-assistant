package mcassistant.core;

/** 凭据存储的最小接口：只做写入、读取、删除，不提供列举。 */
public interface CredentialStore {
    /** 不存在或读取失败时返回 {@code null}。 */
    String read(String target);

    boolean write(String target, String secret);

    boolean delete(String target);
}

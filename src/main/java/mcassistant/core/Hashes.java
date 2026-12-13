package mcassistant.core;

import static mcassistant.core.Messages.tr;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** 只用于生成不可逆标记的短哈希（凭据目标名、端点指纹），不保存原始内容。 */
public final class Hashes {
    private Hashes() {
    }

    public static String shortHash(String value, int hexChars) {
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(tr("SHA-256 不可用", "SHA-256 unavailable"), e);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte b : digest) {
            hex.append(Character.forDigit((b >> 4) & 0xF, 16));
            hex.append(Character.forDigit(b & 0xF, 16));
        }
        int limit = Math.max(1, Math.min(hexChars, hex.length()));
        return hex.substring(0, limit);
    }
}

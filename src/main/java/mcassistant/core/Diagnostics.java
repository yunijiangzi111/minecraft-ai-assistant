package mcassistant.core;

import static mcassistant.core.Messages.tr;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;

/**
 * 诊断日志：每行只有时间、请求编号、错误类别、耗时与端点短哈希。
 * 绝不记录问题正文、回答正文、认证头、原始异常或本地配置。
 */
public final class Diagnostics {
    private final Path file;
    private String lastError = "";

    public Diagnostics(Path file) {
        this.file = file;
    }

    public Path file() {
        return file;
    }

    public String lastError() {
        return lastError;
    }

    /** 端点只以短哈希出现，便于区分服务而不泄露地址细节。 */
    public void record(String requestId, ApiOutcome outcome, long elapsedMs, String endpoint) {
        record(requestId, outcome.code(), elapsedMs, endpoint);
    }

    /** 搜索等非问答请求只记录类别代码，同样不写正文。 */
    public void record(String requestId, String code, long elapsedMs, String endpoint) {
        String tag = endpoint == null || endpoint.isBlank()
                ? "-" : Hashes.shortHash(endpoint.strip(), 8);
        String line = Instant.now() + " #" + requestId + " " + code
                + " " + Math.max(0, elapsedMs) + "ms endpoint=" + tag + System.lineSeparator();
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(file, line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND, StandardOpenOption.WRITE);
            lastError = "";
        } catch (IOException e) {
            lastError = tr("诊断日志写入失败", "Could not write diagnostics.");
        }
    }
}

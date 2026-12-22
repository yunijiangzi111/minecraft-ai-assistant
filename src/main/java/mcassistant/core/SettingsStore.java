package mcassistant.core;

import static mcassistant.core.Messages.tr;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * 普通配置文件读写。仅存端点、模型、凭据引用及玩家主动选择的思考参数；
 * 显式构造 JSON 对象，避免反射带出任何额外字段，也避免 API Key 落盘。
 */
public final class SettingsStore {
    public static final String FILE_NAME = "settings.json";

    private final Path file;
    private String loadError = "";

    public SettingsStore(Path file) {
        this.file = file;
    }

    public Path file() {
        return file;
    }

    /** 最近一次读取的错误说明；成功或文件不存在时为空串。 */
    public String loadError() {
        return loadError;
    }

    public AssistantSettings load() {
        loadError = "";
        if (!Files.isRegularFile(file)) {
            return AssistantSettings.EMPTY;
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            JsonElement root = JsonParser.parseString(raw);
            if (!root.isJsonObject()) {
                loadError = tr("配置文件不是 JSON 对象，已按未配置处理", "Invalid settings. Please configure the assistant.");
                return AssistantSettings.EMPTY;
            }
            JsonObject object = root.getAsJsonObject();
            AssistantSettings settings = new AssistantSettings(stringField(object, "endpoint"),
                    stringField(object, "model"), stringField(object, "credentialTarget"), stringField(object, "effort"));
            String settingsError = validateSettings(settings);
            if (settingsError != null) {
                loadError = tr("配置无法使用，请在设置中更正：", "Update the saved settings: ") + settingsError;
                return AssistantSettings.EMPTY;
            }
            return settings;
        } catch (IOException e) {
            loadError = tr("读取配置失败，已按未配置处理", "Cannot read settings. Please configure the assistant.");
            return AssistantSettings.EMPTY;
        } catch (RuntimeException e) {
            loadError = tr("配置文件格式无法解析，已按未配置处理", "Invalid settings format. Please configure the assistant.");
            return AssistantSettings.EMPTY;
        }
    }

    public void save(AssistantSettings settings) throws IOException {
        String settingsError = validateSettings(settings);
        if (settingsError != null) {
            throw new IOException(settingsError);
        }
        JsonObject object = new JsonObject();
        object.addProperty("endpoint", settings.endpoint());
        object.addProperty("model", settings.model());
        object.addProperty("credentialTarget", settings.credentialTarget());
        if (!settings.effort().isEmpty()) object.addProperty("effort", settings.effort());
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temp = file.resolveSibling(FILE_NAME + ".tmp");
        Files.writeString(temp, object.toString(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        try {
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String validateSettings(AssistantSettings settings) {
        if (settings.equals(AssistantSettings.EMPTY)) return null;
        String error = ModelProvider.endpointError(settings.endpoint());
        if (error != null) return error;
        error = AssistantSettings.modelError(settings.model());
        if (error != null) return error;
        String target = settings.credentialTarget();
        if (!target.isEmpty() && (!target.startsWith(CredentialManager.TARGET_PREFIX)
                || !target.substring(CredentialManager.TARGET_PREFIX.length()).matches("[a-f0-9]{16}"))) {
            return tr("凭据引用无效", "Invalid credential reference.");
        }
        return null;
    }

    private static String stringField(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            return "";
        }
        return element.getAsString();
    }
}

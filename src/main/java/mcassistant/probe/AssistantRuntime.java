package mcassistant.probe;

import mcassistant.chatcmd.ChatCmdBridge;
import mcassistant.core.AssistantSettings;
import mcassistant.core.ChatApiClient;
import mcassistant.core.CredentialManager;
import mcassistant.core.Diagnostics;
import mcassistant.core.QueryEngine;
import mcassistant.core.SettingsStore;
import mcassistant.core.search.SearchApiClient;
import mcassistant.core.search.SearchFlow;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 客户端运行期状态：实例目录下的配置与诊断、凭据绑定关系、公开问答引擎、本地数据与搜索。
 * 只在本机生效：配置与 API Key 按「本实例 + 完整端点」区分，不上传、不进聊天。
 */
public final class AssistantRuntime {
    public static final String DATA_DIR_NAME = "minecraft_ai_assistant";

    private final Path gameDir;
    private final Path baseDir;
    private final SettingsStore settingsStore;
    private final Diagnostics diagnostics;
    private final CredentialManager credentials = new CredentialManager();
    private final LocalKnowledge localKnowledge = new LocalKnowledge();
    private final ExecutorService background = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "mcassistant-request");
        thread.setDaemon(true);
        return thread;
    });

    private AssistantSettings settings;
    private String startupNotice = "";
    private QueryEngine engine;
    private SearchFlow searchFlow;

    public AssistantRuntime(Path gameDir) {
        this.gameDir = gameDir.toAbsolutePath().normalize();
        this.baseDir = this.gameDir.resolve(DATA_DIR_NAME);
        this.settingsStore = new SettingsStore(baseDir.resolve("config").resolve(SettingsStore.FILE_NAME));
        this.diagnostics = new Diagnostics(baseDir.resolve("logs").resolve("diagnostics.log"));
        this.settings = settingsStore.load();
        this.startupNotice = settingsStore.loadError();
        if (!credentials.hasPersistentStore()) {
            startupNotice = join(startupNotice, "Windows 凭据管理器不可用，API Key 只会保存在本次运行的内存中");
        }
        String conflict = ChatCmdBridge.conflictNotice();
        if (!conflict.isEmpty()) {
            startupNotice = join(startupNotice, conflict);
        }
    }

    public static AssistantRuntime createDefault() {
        return new AssistantRuntime(FMLPaths.GAMEDIR.get());
    }

    public Path gameDir() {
        return gameDir;
    }

    public Path baseDir() {
        return baseDir;
    }

    public AssistantSettings settings() {
        return settings;
    }

    public String startupNotice() {
        return startupNotice;
    }

    public String notice() {
        String keyNotice = credentials.notice();
        return keyNotice.isEmpty() ? startupNotice : join(startupNotice, keyNotice);
    }

    /** 当前端点的凭据目标名；端点变更后旧绑定自然失效。 */
    public String expectedTarget() {
        return CredentialManager.targetFor(gameDir, settings.endpoint());
    }

    /** 搜索 Key 的凭据目标名：端点固定，因此目标名稳定。 */
    public String searchTarget() {
        return CredentialManager.targetFor(gameDir, SearchApiClient.ENDPOINT);
    }

    public boolean hasBoundKey() {
        return !settings.credentialTarget().isEmpty()
                && settings.credentialTarget().equals(expectedTarget())
                && credentials.read(settings.credentialTarget()) != null;
    }

    public String boundKeyHint() {
        String key = currentKey();
        if (key == null || key.isEmpty()) {
            return "未绑定";
        }
        return "已绑定（" + key.length() + " 字符，不回显内容）";
    }

    public String currentKey() {
        if (settings.credentialTarget().isEmpty()) {
            return null;
        }
        if (!settings.credentialTarget().equals(expectedTarget())) {
            return null;
        }
        String key = credentials.read(settings.credentialTarget());
        return key == null || key.isBlank() ? null : key;
    }

    // ---- 搜索凭据：与模型凭据互相独立，目标名由固定端点算出 ----

    public boolean hasSearchKey() {
        String key = searchKey();
        return key != null && !key.isEmpty();
    }

    public String searchKeyHint() {
        String key = searchKey();
        if (key == null || key.isEmpty()) {
            return "未绑定";
        }
        return "已绑定（" + key.length() + " 字符，不回显内容）";
    }

    public String searchKey() {
        String key = credentials.read(searchTarget());
        return key == null || key.isBlank() ? null : key;
    }

    public SaveResult saveSearchKey(String enteredKey) {
        String key = enteredKey == null ? "" : enteredKey.strip();
        if (key.isEmpty()) {
            return new SaveResult(false, "搜索 Key 不能为空");
        }
        String keyError = AssistantSettings.keyError(key);
        if (keyError != null) {
            return new SaveResult(false, keyError);
        }
        credentials.write(searchTarget(), key);
        searchFlow().invalidate();
        String notice = credentials.notice();
        if (!notice.isEmpty()) {
            return new SaveResult(true, "搜索 Key 已保存，但" + notice);
        }
        return new SaveResult(true, "搜索 Key 已保存到本实例（与模型 Key 分开存放）");
    }

    public SaveResult deleteSearchKey() {
        if (!hasSearchKey()) {
            return new SaveResult(false, "本机没有已保存的搜索 Key");
        }
        boolean deleted = credentials.delete(searchTarget());
        searchFlow().invalidate();
        if (!deleted) {
            return new SaveResult(false, "系统凭据删除未确认，请重启后再次删除");
        }
        return new SaveResult(true, "已删除本机保存的搜索 Key");
    }

    /** 保存端点、模型 ID，并按需写入/更新 Key。返回给界面显示的结果文案。 */
    public SaveResult saveSettings(String endpoint, String model, String enteredKey) {
        String endpointError = AssistantSettings.endpointError(endpoint);
        if (endpointError != null) {
            return new SaveResult(false, endpointError);
        }
        String modelError = AssistantSettings.modelError(model);
        if (modelError != null) {
            return new SaveResult(false, modelError);
        }
        String key = enteredKey == null ? "" : enteredKey.strip();
        if (!key.isEmpty()) {
            String keyError = AssistantSettings.keyError(key);
            if (keyError != null) {
                return new SaveResult(false, keyError);
            }
        }
        AssistantSettings candidate = AssistantSettings.of(endpoint, model);
        String target = CredentialManager.targetFor(gameDir, candidate.endpoint());
        String keyForEndpoint = key.isEmpty() ? credentials.read(target) : key;
        if (keyForEndpoint == null) {
            return new SaveResult(false, "这是新端点，请重新输入 API Key 以确认绑定");
        }
        endpointError = AssistantSettings.endpointError(candidate.endpoint(), keyForEndpoint);
        if (endpointError != null) {
            return new SaveResult(false, endpointError);
        }
        if (!key.isEmpty()) {
            credentials.write(target, key);
        }
        try {
            settingsStore.save(candidate.withCredentialTarget(target));
        } catch (IOException e) {
            return new SaveResult(false, "保存配置失败：" + e.getClass().getSimpleName());
        }
        AssistantSettings previous = settings;
        settings = settingsStore.load();
        if (engine != null) {
            engine.cancelPreset();
        }
        if (searchFlow != null) {
            // 切换设置后，之前没执行的搜索授权一律作废
            searchFlow.invalidate();
        }
        if (!previous.endpoint().equals(settings.endpoint()) || !previous.model().equals(settings.model())) {
            localKnowledge.invalidate();
        }
        String notice = credentials.notice();
        if (!notice.isEmpty()) {
            return new SaveResult(true, "配置已保存，但" + notice);
        }
        return new SaveResult(true, "配置已保存并绑定到本实例与当前端点");
    }

    /** 删除本机保存的 Key 并解除绑定。 */
    public SaveResult deleteKey() {
        if (settings.credentialTarget().isEmpty()) {
            return new SaveResult(false, "本机没有已绑定的 API Key");
        }
        boolean deleted = credentials.delete(settings.credentialTarget());
        try {
            settingsStore.save(settings.withCredentialTarget(""));
        } catch (IOException e) {
            return new SaveResult(false, "删除 Key 失败：" + e.getClass().getSimpleName());
        }
        settings = settingsStore.load();
        if (!deleted) {
            return new SaveResult(false, "系统凭据删除未确认，请重启后再次删除");
        }
        return new SaveResult(true, "已删除本机保存的 API Key");
    }

    public void invalidateLocalData() {
        localKnowledge.invalidate();
    }

    public QueryEngine engine() {
        if (engine == null) {
            Minecraft minecraft = Minecraft.getInstance();
            engine = new QueryEngine(this::localLine, this::publicLine, this::settings, this::currentKey,
                    this::searchKey, new ChatApiClient(), diagnostics, background, minecraft);
            engine.setLocalProvider(localKnowledge);
            engine.setCommandRunner(this::runCommand);
        }
        return engine;
    }

    public SearchFlow searchFlow() {
        if (searchFlow == null) {
            Minecraft minecraft = Minecraft.getInstance();
            searchFlow = new SearchFlow(this::localLine, this::publicLine, this::settings, this::currentKey,
                    this::searchKey, new SearchApiClient(), new ChatApiClient(), diagnostics,
                    background, minecraft);
        }
        return searchFlow;
    }

    /** 预设执行：走玩家自己的命令通道，权限由服务器校验，客户端不绕过任何检查。 */
    private void runCommand(String command) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.player == null) {
            return;
        }
        minecraft.player.connection.sendCommand(command);
    }

    public void resetSession() {
        if (engine != null) {
            engine.reset();
        }
        if (searchFlow != null) {
            searchFlow.reset();
        }
        localKnowledge.invalidate();
        ChatCmdBridge.resetSession();
    }

    public void shutdown() {
        background.shutdownNow();
    }

    private void localLine(String line) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.gui == null) {
            return;
        }
        minecraft.gui.getChat().addMessage(AssistantProbe.replyDisplay(line, Component.literal(line)));
    }

    private void publicLine(String line) {
        // 统一走合包桥接：给 AI 自己的公共消息打上守卫，避免被 # 解析或清掉待确认
        ChatCmdBridge.sendAssistantChat(line);
    }

    private static String join(String first, String second) {
        if (first == null || first.isEmpty()) {
            return second == null ? "" : second;
        }
        if (second == null || second.isEmpty()) {
            return first;
        }
        return first + "；" + second;
    }

    public record SaveResult(boolean ok, String message) {
    }
}

package mcassistant.probe;

import mcassistant.ui.UiText;
import mcassistant.chatcmd.ChatCmdBridge;
import mcassistant.core.AssistantSettings;
import mcassistant.core.ModelProvider;
import mcassistant.core.Redactor;
import mcassistant.core.ChatApiClient;
import mcassistant.core.CommandRequest;
import mcassistant.core.EffectRequest;
import mcassistant.core.CredentialManager;
import mcassistant.core.Diagnostics;
import mcassistant.core.QueryEngine;
import mcassistant.core.SettingsStore;
import mcassistant.core.search.SearchApiClient;
import mcassistant.core.search.SearchFlow;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.ClientCommandHandler;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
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

    public String modelStatus() {
        if (!settings.isConfigured() || Redactor.hasSensitive(settings.model(), currentKey(), searchKey())) {
            return UiText.tr("[AI] 尚未配置有效模型，按 F8 设置", "[AI] Press F8 to configure a model.");
        }
        return "[AI] " + ModelProvider.of(settings.endpoint()).displayName(UiText.english()) + " · " + settings.model()
                + (hasBoundKey() ? "" : UiText.tr("（未绑定 Key）", " (no key)"));
    }

    private SettingsStore profile(ModelProvider provider) {
        return new SettingsStore(baseDir.resolve("config/profiles").resolve(provider.name())
                .resolve(SettingsStore.FILE_NAME));
    }

    public AssistantSettings savedModel(ModelProvider provider) {
        if (settings.isConfigured() && ModelProvider.of(settings.endpoint()) == provider) return settings;
        AssistantSettings saved = profile(provider).load();
        return saved.isConfigured() && ModelProvider.of(saved.endpoint()) == provider
                ? saved : provider.defaults();
    }

    public boolean hasKeyFor(String endpoint) {
        return ModelProvider.endpointError(endpoint) == null
                && credentials.read(CredentialManager.targetFor(gameDir, endpoint)) != null;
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
        if (settings.credentialTarget().isEmpty() || ModelProvider.endpointError(settings.endpoint()) != null) {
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
        searchFlow().invalidateModel();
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
        searchFlow().invalidateModel();
        if (!deleted) {
            return new SaveResult(false, "系统凭据删除未确认，请重启后再次删除");
        }
        return new SaveResult(true, "已删除本机保存的搜索 Key");
    }

    /** 保存端点、模型 ID，并按需写入/更新 Key。返回给界面显示的结果文案。 */
    public SaveResult saveSettings(String endpoint, String model, String enteredKey) {
        String endpointError = ModelProvider.endpointError(endpoint);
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
        if (Redactor.hasSensitive(candidate.model(), keyForEndpoint, searchKey())
                || Redactor.hasSensitive(candidate.endpoint(), keyForEndpoint, searchKey())
                || Redactor.hasSensitive(candidate.model(), currentKey())
                || Redactor.hasSensitive(candidate.endpoint(), currentKey())) {
            return new SaveResult(false, "地址或模型 ID 包含疑似密钥，请检查输入框");
        }
        try {
            // 为旧版配置补存上一次的选择。这里只写公开的端点和模型 ID。
            if (settings.isConfigured() && !Redactor.hasSensitive(settings.model(), currentKey(), searchKey())) {
                profile(ModelProvider.of(settings.endpoint())).save(settings.withCredentialTarget(""));
            }
            settingsStore.save(candidate.withCredentialTarget(target));
        } catch (IOException e) {
            return new SaveResult(false, "保存配置失败：" + e.getClass().getSimpleName());
        }
        if (!key.isEmpty()) credentials.write(target, key);
        settings = candidate.withCredentialTarget(target);
        invalidateModel();
        localKnowledge.invalidate();
        String notice = credentials.notice();
        if (!notice.isEmpty()) {
            return new SaveResult(true, "配置已保存，但" + notice);
        }
        return new SaveResult(true, "配置已保存并绑定到本实例与当前端点");
    }

    private void invalidateModel() {
        if (engine != null) engine.invalidateModel();
        if (searchFlow != null) searchFlow.invalidateModel();
    }

    /** 只删除界面当前所选端点的凭据，不信任配置文件中提供的目标名。 */
    public SaveResult deleteKey(String endpoint) {
        if (!hasKeyFor(endpoint)) return new SaveResult(false, "此接口尚未绑定 Key");
        String target = CredentialManager.targetFor(gameDir, endpoint);
        if (target.equals(expectedTarget())) {
            try {
                settingsStore.save(settings.withCredentialTarget(""));
            } catch (IOException e) {
                return new SaveResult(false, "无法解除当前配置的绑定");
            }
            settings = settings.withCredentialTarget("");
            invalidateModel();
        }
        if (!credentials.delete(target)) return new SaveResult(false, "系统凭据删除未确认，请重启后检查");
        return new SaveResult(true, "已删除所选接口的 Key");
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
            engine.setProposalChecks(this::proposalContext, this::proposalAllowed);
            engine.setConfirmationControls(this::localConfirmationControls);
            engine.setActionResolver(this::prepareAction);
            engine.setCommandCatalog(this::commandRoots, this::commandUsage);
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

    private record ProposalContext(LocalPlayer player, ClientLevel level, ClientPacketListener connection) {}

    private ProposalContext proposalContext() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.player == null || minecraft.level == null || minecraft.getConnection() == null) {
            return null;
        }
        return new ProposalContext(minecraft.player, minecraft.level, minecraft.getConnection());
    }

    private boolean proposalAllowed(String command) {
        ProposalContext context = proposalContext();
        if (context == null) {
            return false;
        }
        var connection = context.connection();
        var parsed = connection.getCommands().parse(command, connection.getSuggestionsProvider());
        return !parsed.getReader().canRead() && parsed.getExceptions().isEmpty()
                && parsed.getContext().getLastChild().getCommand() != null;
    }

    private List<String> commandRoots() {
        var context = proposalContext();
        if (context == null) return List.of();
        var clientOnly = ClientCommandHandler.getDispatcher();
        return context.connection().getCommands().getRoot().getChildren().stream()
                .map(node -> node.getName())
                .filter(name -> clientOnly == null || clientOnly.getRoot().getChild(name) == null)
                .sorted().toList();
    }

    private String commandUsage(String name) {
        var context = proposalContext();
        if (context == null) return "";
        var commands = context.connection().getCommands();
        var node = commands.getRoot().getChild(name);
        if (node == null) return "";
        var target = node.getRedirect() == null ? node : node.getRedirect();
        var paths = commands.getAllUsage(target, context.connection().getSuggestionsProvider(), true);
        StringBuilder usage = new StringBuilder();
        for (String path : paths) {
            if (usage.length() + name.length() + path.length() > 24000) break;
            usage.append(name).append(' ').append(path).append('\n');
        }
        return usage.toString().strip();
    }

    private QueryEngine.Action prepareAction(String question) {
        String request = CommandRequest.imperative(question);
        if (CommandRequest.toStronghold(request)) {
            if (Minecraft.getInstance().getSingleplayerServer() == null) {
                return new QueryEngine.Action("传送到要塞内部目前支持单人和自己开房的世界。", null);
            }
            if (!proposalAllowed("teleport @s ~ ~ ~") || !proposalAllowed("locate structure #minecraft:eye_of_ender_located")) {
                return new QueryEngine.Action("传送到要塞需要当前世界的定位和传送权限。", null);
            }
            return new QueryEngine.Action("传送到最近的要塞内部", StrongholdTravel::start);
        }
        var effect = EffectRequest.resolve(request, () -> Minecraft.getInstance().player.getActiveEffects().stream()
                .map(instance -> new EffectRequest.Effect(instance.getEffect().getRegisteredName(),
                        instance.getEffect().value().getDisplayName().getString())).toList());
        List<String> commands;
        if (effect != null) {
            if (!effect.notice().isEmpty()) return new QueryEngine.Action(effect.notice(), null);
            commands = List.of(effect.command());
        } else if (question.startsWith("执行 /")) {
            commands = List.of(question.substring("执行 /".length()).strip());
        } else {
            commands = ChatCmdBridge.proposedCommands(request);
        }
        if (commands.isEmpty()) return null;
        String preview = "/" + String.join(" → /", commands);
        if (!commands.stream().allMatch(this::proposalAllowed)) {
            return new QueryEngine.Action("当前连接无法使用 " + preview + "，请检查命令和权限。", null);
        }
        return new QueryEngine.Action(preview, () -> {
            if (!commands.stream().allMatch(this::proposalAllowed)) {
                localLine("[AI] 当前连接的命令或权限已变更，请重新提出操作");
                return;
            }
            commands.forEach(this::runCommand);
            localLine("[AI] 已提交 " + preview);
        });
    }

    /** 预设及提案都经由本地玩家连接提交。 */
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

    /** 玩家实体重建时撤销依赖旧实体的操作，联机聊天仍使用原连接。 */
    public void onPlayerReplaced() {
        if (engine != null) {
            engine.cancelPreset();
        }
        if (searchFlow != null) {
            searchFlow.invalidate();
        }
        localKnowledge.invalidate();
        ChatCmdBridge.resetSession();
    }

    public void setPublicAnswers(boolean enabled) {
        engine().setPublicAnswers(enabled);
        if (!enabled) {
            searchFlow().stopSharing();
        }
        localLine(enabled ? UiText.tr("[AI] 公开问答已开启。新问题和回复会发到当前游戏的普通聊天。", "[AI] Public chat enabled. Questions and replies will be shared.")
                : UiText.tr("[AI] 公开问答已关闭。未发出的问答只在本机显示。", "[AI] Public chat off. Unsent replies stay private."));
    }

    public void shutdown() {
        background.shutdownNow();
    }

    private void localLine(String line) {
        if (UiText.english()) {
            line = switch (line) {
                case "[AI] 尚未完成配置，请按 F8 打开设置" -> "[AI] Press F8 to set up a model.";
                case "[AI] 本机没有可用的 API Key，请按 F8 打开设置重新保存" -> "[AI] Press F8 to enter your API key.";
                case "[AI] 上一个请求仍在进行，请稍后再试" -> "[AI] A request is still in progress.";
                case "[AI] 当前模型接口未接受指令工具，本次按普通问答处理。" ->
                        "[AI] Tools unavailable. Retrying as a plain chat request.";
                default -> line;
            };
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.gui == null) {
            return;
        }
        minecraft.gui.getChat().addMessage(AssistantProbe.chatDisplay(line, Component.literal(line)));
    }

    private void localConfirmationControls(String token, String command) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.gui == null) {
            return;
        }
        boolean travel = command.equals("传送到最近的要塞内部");
        String detail = travel || command.startsWith("/") ? command : "/" + command;
        Component controls = Component.literal("[AI] " + detail + "  ")
                .append(confirmationButton(travel ? UiText.tr("[确认传送]", "[Teleport]") : UiText.tr("[确认执行]", "[Confirm]"), ChatFormatting.GREEN,
                        "/ai apply " + token, UiText.tr("点击确认：", "Confirm ") + detail));
        minecraft.gui.getChat().addMessage(controls);
    }

    private static Component confirmationButton(String label, ChatFormatting color, String action, String hint) {
        return Component.literal(label).withStyle(style -> style.withColor(color)
                .withBold(true)
                .withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, action))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(hint))));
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

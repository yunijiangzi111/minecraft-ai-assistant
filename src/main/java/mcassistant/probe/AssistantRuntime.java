package mcassistant.probe;

import static mcassistant.core.Messages.tr;

import mcassistant.ui.UiText;
import mcassistant.ui.RecipeSearchScreen;
import mcassistant.chatcmd.ChatCmdBridge;
import mcassistant.core.AssistantSettings;
import mcassistant.core.ModelProvider;
import mcassistant.core.ModelRoute;
import mcassistant.core.ModelReceipts;
import mcassistant.core.local.TerminalSession;
import mcassistant.core.Redactor;
import mcassistant.core.local.RecipeQuery;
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

    private final ModelReceipts receipts = new ModelReceipts();
    private final TerminalSession session = new TerminalSession();
    private final RecipeDesk desk = new RecipeDesk(this, localKnowledge);
    private AssistantSettings deepSeek;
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
        AssistantSettings saved = profile(ModelProvider.DEEPSEEK).load();
        // Pre-0.8 profiles intentionally omitted target names. Only the exact official endpoint
        // of an existing saved profile may be rebound to this instance's own credential.
        if (saved.isConfigured() && ModelProvider.DEEPSEEK.endpoint.equals(saved.endpoint())
                && saved.credentialTarget().isEmpty()) {
            saved = saved.withCredentialTarget(CredentialManager.targetFor(this.gameDir, saved.endpoint()));
        }
        deepSeek = ModelRoute.choose("ds", settings, saved);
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

    public TerminalSession session() { return session; }
    public RecipeDesk desk() { return desk; }

    public ModelRoute route(String command) {
        return ModelRoute.forCommand(command, settings, deepSeek, gameDir, credentials::read);
    }

    /** Called when opening the UI or saving, never per frame. */
    public String configuredId(String command) {
        var route = route(command);
        var selected = route.settings();
        if (!selected.isConfigured() || Redactor.hasSensitive(selected.model(), route.key(), searchKey()))
            return tr("未配置", "Not set");
        return selected.model();
    }

    public String modelStatus() { return modelStatus("ai"); }

    public String modelStatus(String command) {
        var route = route(command);
        var selected = route.settings();
        String prefix = "/" + command + " · ";
        if (!selected.isConfigured() || Redactor.hasSensitive(selected.model(), route.key(), searchKey())) {
            return prefix + ("ds".equals(command) ? "DeepSeek · " : "")
                    + tr("未配置，按 F8 设置", "Not configured. Press F8.");
        }
        return prefix + tr("配置 ", "ID ") + selected.model()
                + (route.key() == null ? tr("（未绑定 Key）", " (no key)") : "")
                + tr("  ·  回传 ", "  ·  API ") + receipts.display(selected);
    }

    public String reportedModel(String endpoint, String model, String effort) {
        var value = AssistantSettings.of(endpoint, model).withEffort(effort);
        if (!value.isConfigured()) return tr("暂无回执", "No response yet");
        return receipts.display(value.withCredentialTarget(CredentialManager.targetFor(gameDir, value.endpoint())));
    }

    private SettingsStore profile(ModelProvider provider) {
        return new SettingsStore(baseDir.resolve("config/profiles").resolve(provider.name())
                .resolve(SettingsStore.FILE_NAME));
    }

    public AssistantSettings savedModel(ModelProvider provider) {
        if (settings.isConfigured() && ModelProvider.of(settings.endpoint()) == provider) return settings;
        if (provider == ModelProvider.DEEPSEEK && deepSeek.isConfigured()) return deepSeek;
        AssistantSettings saved = profile(provider).load();
        return saved.isConfigured() && ModelProvider.of(saved.endpoint()) == provider
                ? saved : provider.defaults();
    }

    public boolean hasKeyFor(String endpoint) {
        return ModelProvider.endpointError(endpoint) == null
                && credentials.read(CredentialManager.targetFor(gameDir, endpoint)) != null;
    }

    public String startupNotice() {
        String note = startupNotice.isEmpty() ? "" : tr("配置读取失败，请按 F8 检查设置。",
                "Unable to load settings. Press F8 to review them.");
        if (!credentials.hasPersistentStore()) {
            note = join(note, tr("Windows 凭据管理器不可用，API Key 只会保存在本次运行的内存中",
                    "Windows Credential Manager unavailable. Keys are kept in memory only for this session."));
        }
        return join(note, ChatCmdBridge.conflictNotice());
    }

    public String notice() {
        String keyNotice = credentials.notice();
        return keyNotice.isEmpty() ? startupNotice() : join(startupNotice(), keyNotice);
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
            return tr("未绑定", "Not linked");
        }
        return tr("已绑定（", "Saved (") + key.length() + tr(" 字符，不回显内容）", " characters, hidden)");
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
            return tr("未绑定", "Not linked");
        }
        return tr("已绑定（", "Saved (") + key.length() + tr(" 字符，不回显内容）", " characters, hidden)");
    }

    public String searchKey() {
        String key = credentials.read(searchTarget());
        return key == null || key.isBlank() ? null : key;
    }

    public SaveResult saveSearchKey(String enteredKey) {
        String key = enteredKey == null ? "" : enteredKey.strip();
        if (key.isEmpty()) {
            return new SaveResult(false, tr("搜索 Key 不能为空", "Enter a search key."));
        }
        String keyError = AssistantSettings.keyError(key);
        if (keyError != null) {
            return new SaveResult(false, keyError);
        }
        credentials.write(searchTarget(), key);
        searchFlow().invalidateModel();
        String notice = credentials.notice();
        if (!notice.isEmpty()) {
            return new SaveResult(true, tr("搜索 Key 已保存，但", "Search key saved. ") + notice);
        }
        return new SaveResult(true, tr("搜索 Key 已保存到本实例（与模型 Key 分开存放）", "Search key saved separately for this instance."));
    }

    public SaveResult deleteSearchKey() {
        if (!hasSearchKey()) {
            return new SaveResult(false, tr("本机没有已保存的搜索 Key", "No search key saved."));
        }
        boolean deleted = credentials.delete(searchTarget());
        searchFlow().invalidateModel();
        if (!deleted) {
            return new SaveResult(false, tr("系统凭据删除未确认，请重启后再次删除", "Could not confirm deletion. Restart and try again."));
        }
        return new SaveResult(true, tr("已删除本机保存的搜索 Key", "Search key deleted."));
    }

    /** 保存端点、模型 ID，并按需写入/更新 Key。返回给界面显示的结果文案。 */
    public SaveResult saveSettings(String endpoint, String model, String enteredKey) {
        return saveSettings(endpoint, model, enteredKey, "", true);
    }

    public SaveResult saveSettings(String endpoint, String model, String enteredKey, String effort, boolean activate) {
        if (!activate && !ModelProvider.DEEPSEEK.endpoint.equals(endpoint))
            return new SaveResult(false, tr("仅 DeepSeek 可单独保存为 /ds", "Only DeepSeek can be saved for /ds."));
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
        AssistantSettings candidate = AssistantSettings.of(endpoint, model).withEffort(effort);
        String target = CredentialManager.targetFor(gameDir, candidate.endpoint());
        String keyForEndpoint = key.isEmpty() ? credentials.read(target) : key;
        if (keyForEndpoint == null) {
            return new SaveResult(false, tr("这是新端点，请重新输入 API Key 以确认绑定", "Enter the API key for this endpoint."));
        }
        endpointError = AssistantSettings.endpointError(candidate.endpoint(), keyForEndpoint);
        if (endpointError != null) {
            return new SaveResult(false, endpointError);
        }
        if (Redactor.hasSensitive(candidate.model(), keyForEndpoint, searchKey())
                || Redactor.hasSensitive(candidate.endpoint(), keyForEndpoint, searchKey())
                || Redactor.hasSensitive(candidate.model(), currentKey())
                || Redactor.hasSensitive(candidate.endpoint(), currentKey())) {
            return new SaveResult(false, tr("地址或模型 ID 包含疑似密钥，请检查输入框", "Possible credentials in the URL or model ID."));
        }
        boolean active = activate || candidate.endpoint().equals(settings.endpoint());
        candidate = candidate.withCredentialTarget(target);
        try {
            if (active) {
                if (settings.isConfigured() && !settings.endpoint().equals(candidate.endpoint())
                        && !Redactor.hasSensitive(settings.model(), currentKey(), searchKey())) {
                    profile(ModelProvider.of(settings.endpoint())).save(settings);
                }
                settingsStore.save(candidate);
            } else {
                profile(ModelProvider.DEEPSEEK).save(candidate);
            }
        } catch (IOException e) {
            return new SaveResult(false, tr("保存配置失败：", "Failed to save settings: ") + e.getClass().getSimpleName());
        }
        if (!key.isEmpty()) {
            credentials.write(target, key);
            receipts.forget(candidate.endpoint());
        }
        if (active) settings = candidate;
        if (ModelProvider.DEEPSEEK.endpoint.equals(candidate.endpoint())) deepSeek = candidate;
        invalidateModel();
        localKnowledge.invalidate();
        String notice = credentials.notice();
        if (!notice.isEmpty()) {
            return new SaveResult(true, tr("配置已保存，但", "Settings saved. ") + notice);
        }
        return new SaveResult(true, tr("配置已保存并绑定到本实例与当前端点", "Settings saved for this endpoint."));
    }

    private void invalidateModel() {
        if (engine != null) engine.invalidateModel();
        if (searchFlow != null) searchFlow.invalidateModel();
    }

    /** 只删除界面当前所选端点的凭据，不信任配置文件中提供的目标名。 */
    public SaveResult deleteKey(String endpoint) {
        if (!hasKeyFor(endpoint)) return new SaveResult(false, tr("此接口尚未绑定 Key", "No key saved for this endpoint."));
        String target = CredentialManager.targetFor(gameDir, endpoint);
        if (target.equals(expectedTarget())) {
            try {
                settingsStore.save(settings.withCredentialTarget(""));
            } catch (IOException e) {
                return new SaveResult(false, tr("无法解除当前配置的绑定", "Could not unlink the current key."));
            }
            settings = settings.withCredentialTarget("");
            invalidateModel();
        }
        if (ModelProvider.DEEPSEEK.endpoint.equals(endpoint)) {
            deepSeek = deepSeek.withCredentialTarget("");
            invalidateModel();
        }
        receipts.forget(endpoint);
        if (!credentials.delete(target)) return new SaveResult(false, tr("系统凭据删除未确认，请重启后检查", "Could not confirm deletion. Check after restarting."));
        return new SaveResult(true, tr("已删除所选接口的 Key", "Key deleted for this endpoint."));
    }

    public void invalidateLocalData() {
        localKnowledge.invalidate();
        desk.invalidate();
    }

    public QueryEngine engine() {
        if (engine == null) {
            Minecraft minecraft = Minecraft.getInstance();
            engine = new QueryEngine(this::localLine, this::publicLine, this::settings, this::currentKey,
                    this::searchKey, new ChatApiClient(), diagnostics, background, minecraft);
            engine.setLocalProvider(localKnowledge);
            engine.setReceipts(receipts);
            engine.setConversation(session::record);
            engine.setGuide(desk::present);
            engine.setRecipeLinks(this::localRecipeLinks);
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
            searchFlow.setReceipts(receipts);
            searchFlow.setConversation(session::record);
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
                return new QueryEngine.Action(tr("传送到要塞内部目前支持单人和自己开房的世界。", "Stronghold travel requires single player or a world you host."), null);
            }
            if (!proposalAllowed("teleport @s ~ ~ ~") || !proposalAllowed("locate structure #minecraft:eye_of_ender_located")) {
                return new QueryEngine.Action(tr("传送到要塞需要当前世界的定位和传送权限。", "You need permission to locate structures and teleport."), null);
            }
            return new QueryEngine.Action(tr("传送到最近的要塞内部", "Teleport inside the nearest stronghold"), StrongholdTravel::start);
        }
        var effect = EffectRequest.resolve(request, () -> Minecraft.getInstance().player.getActiveEffects().stream()
                .map(instance -> new EffectRequest.Effect(instance.getEffect().getRegisteredName(),
                        instance.getEffect().value().getDisplayName().getString())).toList());
        List<String> commands;
        if (effect != null) {
            if (!effect.notice().isEmpty()) return new QueryEngine.Action(effect.notice(), null);
            commands = List.of(effect.command());
        } else if (CommandRequest.explicit(question) != null) {
            commands = List.of(CommandRequest.explicit(question));
        } else {
            commands = ChatCmdBridge.proposedCommands(request);
        }
        if (commands.isEmpty()) return null;
        String preview = "/" + String.join(" → /", commands);
        if (!commands.stream().allMatch(this::proposalAllowed)) {
            return new QueryEngine.Action(tr("当前连接无法使用 ", "Command unavailable: ") + preview + tr("，请检查命令和权限。", ". Check syntax and permissions."), null);
        }
        return new QueryEngine.Action(preview, () -> {
            if (!commands.stream().allMatch(this::proposalAllowed)) {
                localLine(tr("[AI] 当前连接的命令或权限已变更，请重新提出操作", "[AI] Commands or permissions changed. Request the action again."));
                return;
            }
            commands.forEach(this::runCommand);
            localLine(tr("[AI] 已提交 ", "[AI] Submitted ") + preview);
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
        receipts.clear();
        session.clear();
        if (engine != null) {
            engine.reset();
        }
        if (searchFlow != null) {
            searchFlow.reset();
        }
        invalidateLocalData();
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
        invalidateLocalData();
        ChatCmdBridge.resetSession();
    }

    public void openRecipes(String draft) {
        Minecraft game = Minecraft.getInstance();
        if (game.player == null || game.level == null) return;
        desk.browse(draft, null);
    }

    public void openTerminal(String draft) {
        Minecraft game = Minecraft.getInstance();
        if (game.player != null && game.level != null) {
            searchFlow().invalidate();
            game.setScreen(new mcassistant.ui.TerminalScreen(this, draft));
        }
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
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.gui == null) {
            return;
        }
        minecraft.gui.getChat().addMessage(AssistantProbe.chatDisplay(line, Component.literal(line)));
    }

    private void localRecipeLinks(List<RecipeQuery.Link> links) {
        var chat = Minecraft.getInstance().gui.getChat();
        var row = Component.literal(tr("[本机] ", "[Local] ")).withStyle(ChatFormatting.GRAY);
        for (var link : links) {
            String command = link.query().command();
            row.append(chatButton("[" + link.label() + "]", ChatFormatting.AQUA, command, command)).append(" ");
        }
        chat.addMessage(row);
    }

    private void localConfirmationControls(String token, String command) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.gui == null) {
            return;
        }
        boolean travel = command.equals(tr("传送到最近的要塞内部", "Teleport inside the nearest stronghold"));
        String detail = travel || command.startsWith("/") ? command : "/" + command;
        Component controls = Component.literal("[AI] " + detail + "  ")
                .append(chatButton(travel ? UiText.tr("[确认传送]", "[Teleport]") : UiText.tr("[确认执行]", "[Confirm]"), ChatFormatting.GREEN,
                        "/ai apply " + token, UiText.tr("点击确认：", "Confirm ") + detail));
        minecraft.gui.getChat().addMessage(controls);
    }

    private static Component chatButton(String label, ChatFormatting color, String action, String hint) {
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
        return first + tr("；", "; ") + second;
    }

    public record SaveResult(boolean ok, String message) {
    }
}

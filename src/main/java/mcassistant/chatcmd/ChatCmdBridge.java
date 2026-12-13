package mcassistant.chatcmd;

import static mcassistant.core.Messages.tr;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import mcassistant.chatcmd.internal.core.AliasTable;
import mcassistant.chatcmd.internal.core.CommandParser;
import mcassistant.chatcmd.internal.core.EnchantSyntax;
import mcassistant.chatcmd.internal.core.ParseResult;
import mcassistant.chatcmd.internal.core.ServerCompat;
import mcassistant.chatcmd.internal.neoforge.RegistryItemIdResolver;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientChatEvent;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 合包版的 ChatCmd 客户端适配层。
 *
 * <p>代码来自 ChatCmd 0.8.2（commit f0e9a00，MIT 许可，见 {@code licenses/ChatCmd-LICENSE-MIT.txt}），
 * 改动只有三处：去掉 {@code @Mod} / {@code @EventBusSubscriber} 注解，改由 AI 助手的模组入口注册事件，
 * 并增加「AI 助手自己发出的公共消息不得影响待确认/定位回执」的守卫。
 *
 * <p>独立性：本类只处理 {@code #} 开头的玩家输入。AI 助手的 {@code /ds} 命令和自动发出的
 * {@code [AI ...]} 公共消息都不经过这里，双方的待确认状态互不干扰。
 */
public final class ChatCmdBridge {

    /** 独立 ChatCmd JAR 的模组 ID；检测到它就不再注册合包内置的 {@code #} 处理。 */
    public static final String STANDALONE_MOD_ID = "chatcmd";

    private static final AliasTable ALIASES = AliasTable.defaultTable();
    private static final CommandParser PARSER = new CommandParser(ALIASES,
            new RegistryItemIdResolver(), EnchantSyntax.ITEM_COMPONENT);

    /** 逃生通道的重入守卫：{@code ClientChatEvent} 在 {@code sendChat} 的第一行同步触发。 */
    private static boolean sendingEscapeChat;

    /** 「正在等结构查找的回执」标记。 */
    private static boolean awaitingLocate;

    /** 待确认的高危指令。 */
    private static List<String> pendingConfirm = List.of();

    /** AI 助手自己发公共消息时的重入守卫：这类消息不参与 {@code #} 解析。 */
    private static boolean assistantSending;

    private static boolean disabled;

    private static final Pattern LOCATE_COORDS =
            Pattern.compile("\\[\\s*(-?\\d+)\\s*[,，]\\s*(~|-?\\d+)\\s*[,，]\\s*(-?\\d+)\\s*\\]");

    /** AI 助手的公共消息前缀；这类消息只展示，不能创建或清掉本地操作。 */
    private static final String ASSISTANT_PREFIX = "[AI ";

    /** Shift+3 打开聊天框并预填 {@code #}，与原版 {@code /} 键一致。 */
    private static KeyMapping openChat;

    private ChatCmdBridge() {
    }

    /**
     * 由 AI 助手模组入口在构造阶段调用。
     *
     * @param standaloneChatCmdLoaded 是否检测到独立 ChatCmd JAR
     */
    public static void register(IEventBus modEventBus, boolean standaloneChatCmdLoaded) {
        disabled = standaloneChatCmdLoaded;
        if (disabled) {
            return;
        }
        openChat = new KeyMapping("key.chatcmd.open_chat", KeyConflictContext.IN_GAME,
                KeyModifier.SHIFT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_3, "key.categories.chatcmd");
        modEventBus.addListener(ChatCmdBridge::onRegisterKeyMappings);
        NeoForge.EVENT_BUS.addListener(ChatCmdBridge::onClientTick);
        NeoForge.EVENT_BUS.addListener(ChatCmdBridge::onClientChat);
        NeoForge.EVENT_BUS.addListener(ChatCmdBridge::onClientChatReceived);
    }

    public static boolean isDisabled() {
        return disabled;
    }

    /** 仅构造 /ds 的执行预览，不触发 # 的执行或确认状态。 */
    public static List<String> proposedCommands(String request) {
        String body = CommandParser.normalize(request.startsWith("#") ? request.substring(1) : request);
        // English questions containing ordinary words such as "time" must not trigger a shortcut.
        if (body.matches("[a-z].*") && ALIASES.phrase(body).isEmpty() && !body.matches("(?:give|time|tp|teleport|gamemode|weather|difficulty|gamerule|reset|effect|buff|enchantitem|enchant|locate|xp|clear|summon|spawn)(?: .*)?")) {
            return List.of();
        }
        if (body.isBlank() || (ALIASES.findLongestVerbPrefix(body).isEmpty() && ALIASES.phrase(body).isEmpty())) {
            return List.of();
        }
        ParseResult result = PARSER.parse("#" + body);
        if (result.status() != ParseResult.Status.OK && result.status() != ParseResult.Status.CONFIRM) {
            return List.of();
        }
        boolean adapt = serverEnchantNeedsAdd();
        return result.commands().stream().map(cmd -> ServerCompat.adaptEnchant(cmd, adapt)).toList();
    }

    /** 检测到独立 ChatCmd 时给玩家的一句说明；未冲突时为空串。 */
    public static String conflictNotice() {
        return disabled
                ? tr("检测到独立 ChatCmd JAR，合包内置的 # 已停用；请只保留本合包 JAR 或 ChatCmd 其中一份", "Standalone ChatCmd detected. Built-in # shortcuts are disabled to avoid conflicts.")
                : "";
    }

    /** 断线、换世界时清空待确认与回执标记。 */
    public static void resetSession() {
        pendingConfirm = List.of();
        awaitingLocate = false;
        assistantSending = false;
        sendingEscapeChat = false;
    }

    /**
     * 以玩家身份发出 AI 助手的公共消息。
     *
     * <p>{@code sendChat} 会同步触发 {@link ClientChatEvent}，这里用守卫让那条事件不参与
     * {@code #} 解析，避免把 {@code [AI #1 提问] ...} 当成玩家输入，也避免清掉高危待确认状态。
     */
    public static void sendAssistantChat(String line) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.getConnection() == null) {
            return;
        }
        assistantSending = true;
        try {
            minecraft.getConnection().sendChat(line);
        } finally {
            assistantSending = false;
        }
    }

    private static boolean isAssistantMessage(String message) {
        return message != null && (message.startsWith(ASSISTANT_PREFIX) || message.startsWith("[DS "));
    }

    private static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(openChat);
    }

    /** 轮询快捷键：按下就把聊天框打开，并预填触发前缀。 */
    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        while (openChat.consumeClick()) {
            if (minecraft.screen == null && minecraft.player != null) {
                minecraft.setScreen(new ChatScreen(CommandParser.TRIGGER));
            }
        }
    }

    /** 拦截聊天框提交。 */
    private static void onClientChat(ClientChatEvent event) {
        if (disabled || sendingEscapeChat || assistantSending) {
            return;
        }
        if (isAssistantMessage(event.getMessage())) {
            // AI 助手自己发出的公共消息：只展示，不进解析，也不碰待确认
            return;
        }

        ParseResult result = PARSER.parse(event.getMessage());
        if (result.status() != ParseResult.Status.CONFIRM
                && result.status() != ParseResult.Status.CONFIRM_ACCEPT
                && result.status() != ParseResult.Status.CONFIRM_DECLINE) {
            pendingConfirm = List.of();
        }
        switch (result.status()) {
            case NOT_MY_INPUT -> {
                // 不归本模组管，原样放行
            }
            case ESCAPE_CHAT -> {
                event.setCanceled(true);
                LocalPlayer player = Minecraft.getInstance().player;
                if (player != null) {
                    sendingEscapeChat = true;
                    try {
                        player.connection.sendChat(result.payload());
                    } finally {
                        sendingEscapeChat = false;
                    }
                    player.displayClientMessage(
                            Component.literal(tr("[ChatCmd] 已作为普通聊天发出：", "[ChatCmd] Sent as regular chat: ") + result.payload())
                                    .withStyle(ChatFormatting.GRAY),
                            false);
                }
            }
            case OK -> {
                event.setCanceled(true);
                LocalPlayer player = Minecraft.getInstance().player;
                if (player != null) {
                    executeCommands(player, result.commands());
                    if (!result.hint().isEmpty()) {
                        player.displayClientMessage(
                                Component.literal("[ChatCmd] " + result.hint())
                                        .withStyle(ChatFormatting.YELLOW),
                                false);
                    }
                }
            }
            case CONFIRM -> {
                event.setCanceled(true);
                LocalPlayer player = Minecraft.getInstance().player;
                if (player != null) {
                    pendingConfirm = result.commands();
                    player.displayClientMessage(
                            Component.literal("[ChatCmd] " + result.hint())
                                    .withStyle(ChatFormatting.GOLD),
                            false);
                    displaySuggestions(player, tr("点这里确认或取消：", "Confirm or cancel: "), result.suggestions());
                }
            }
            case CONFIRM_ACCEPT -> {
                event.setCanceled(true);
                LocalPlayer player = Minecraft.getInstance().player;
                List<String> pending = pendingConfirm;
                pendingConfirm = List.of();
                if (player != null) {
                    if (pending.isEmpty()) {
                        player.displayClientMessage(
                                Component.literal(tr("[ChatCmd] 当前没有待确认的指令", "[ChatCmd] No pending command."))
                                        .withStyle(ChatFormatting.GRAY),
                                false);
                    } else {
                        executeCommands(player, pending);
                    }
                }
            }
            case CONFIRM_DECLINE -> {
                event.setCanceled(true);
                LocalPlayer player = Minecraft.getInstance().player;
                boolean hadPending = !pendingConfirm.isEmpty();
                pendingConfirm = List.of();
                if (player != null) {
                    player.displayClientMessage(
                            Component.literal("[ChatCmd] "
                                    + (hadPending ? tr("已取消待确认的指令", "Pending command cancelled.") : tr("当前没有待确认的指令", "No pending command.")))
                                    .withStyle(ChatFormatting.GRAY),
                            false);
                }
            }
            default -> {
                event.setCanceled(true);
                LocalPlayer player = Minecraft.getInstance().player;
                if (player != null) {
                    player.displayClientMessage(
                            Component.literal("[ChatCmd] " + result.hint())
                                    .withStyle(ChatFormatting.RED),
                            false);
                    displaySuggestions(player, tr("你是不是想用：", "Suggestions: "), result.suggestions());
                }
            }
        }
    }

    /** 按顺序把指令发出去，并逐条本地回显；不绕过任何权限校验。 */
    private static void executeCommands(LocalPlayer player, List<String> commands) {
        boolean enchantNeedsAdd = serverEnchantNeedsAdd();
        for (String raw : commands) {
            String command = ServerCompat.adaptEnchant(raw, enchantNeedsAdd);
            player.connection.sendCommand(command);
            if (command.startsWith("locate structure ")) {
                awaitingLocate = true;
            }
            player.displayClientMessage(
                    Component.literal(tr("[ChatCmd] 已执行：/", "[ChatCmd] Submitted: /") + command)
                            .withStyle(ChatFormatting.GRAY),
                    false);
        }
    }

    /** 这台服务器的 {@code /enchant} 是否被换成了子指令形式。 */
    private static boolean serverEnchantNeedsAdd() {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection == null) {
            return false;
        }
        CommandNode<SharedSuggestionProvider> enchant = connection.getCommands().getRoot().getChild("enchant");
        if (enchant == null || enchant.getChild("targets") != null) {
            return false;
        }
        return enchant.getChild("add") instanceof LiteralCommandNode;
    }

    /** 把 {@code /locate} 回执里的坐标渲染成「点一下直接传送」。 */
    private static void onClientChatReceived(ClientChatReceivedEvent event) {
        if (disabled || !awaitingLocate) {
            return;
        }
        if (isAssistantMessage(event.getMessage().getString())) {
            // AI 助手的公开消息不能清掉定位回执
            return;
        }
        awaitingLocate = false;
        Matcher matcher = LOCATE_COORDS.matcher(event.getMessage().getString());
        if (!matcher.find()) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        String target = matcher.group(1) + " " + matcher.group(2) + " " + matcher.group(3);
        Style style = Style.EMPTY
                .withColor(ChatFormatting.GREEN)
                .withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/tp @s " + target))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Component.literal(tr("点击直接传送到 ", "Click to teleport to ") + target)));
        player.displayClientMessage(
                Component.literal(tr("[ChatCmd] 点击传送 → ", "[ChatCmd] Teleport → ")).withStyle(ChatFormatting.GOLD)
                        .append(Component.literal("[" + target + "]").withStyle(style)),
                false);
    }

    /** 把候选渲染成一行可点击的文字（点一下只填入聊天框）。 */
    private static void displaySuggestions(LocalPlayer player, String tip, List<String> suggestions) {
        if (suggestions.isEmpty()) {
            return;
        }
        MutableComponent line = Component.literal("[ChatCmd] " + tip)
                .withStyle(ChatFormatting.GOLD);
        for (int i = 0; i < suggestions.size(); i++) {
            if (i > 0) {
                line.append(Component.literal("  ").withStyle(ChatFormatting.GRAY));
            }
            String suggestion = suggestions.get(i);
            Style style = Style.EMPTY
                    .withColor(ChatFormatting.AQUA)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, suggestion))
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                            Component.literal(tr("点击填入聊天框，回车前还能改", "Click to edit before sending"))));
            line.append(Component.literal(suggestion).withStyle(style));
        }
        player.displayClientMessage(line, false);
    }
}

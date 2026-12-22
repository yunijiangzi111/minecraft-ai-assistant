package mcassistant.probe;

import com.mojang.blaze3d.platform.InputConstants;
import mcassistant.chatcmd.ChatCmdBridge;
import mcassistant.core.Messages;
import mcassistant.core.local.ShortcutCheck;
import net.minecraft.client.gui.screens.ChatScreen;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import mcassistant.ui.ChatToolbar;
import mcassistant.ui.GuidePanel;
import mcassistant.ui.SettingsScreen;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RecipesUpdatedEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.ServerChatEvent;

import java.util.regex.Pattern;

/** 客户端入口：设置快捷键、聊天命令、聊天框入口，并在断线/换世界时丢弃迟到结果。 */
@Mod(value = AssistantProbe.MOD_ID, dist = Dist.CLIENT)
public final class AssistantProbe {
    public static final String MOD_ID = "mcassistant_probe";
    private static final Pattern REPLY_PREFIX = Pattern.compile("\\[(?:DS|AI) #[0-9]+(?: (?:回复|本地|Reply|Local)(?:·续|\\+)?)?\\] ");
    private static final int REPLY_BLUE = 0x86C5FF;
    private static final Pattern QUESTION_PREFIX = Pattern.compile("\\[(?:DS|AI) #[0-9]+ (?:提问|仅本机|搜索|Question|Private|Search)\\] ");
    private static final int QUESTION_GOLD = 0xFFDD88;

    private final AssistantRuntime runtime;
    private final ChatToolbar toolbar;
    private final KeyMapping settingsKey = new KeyMapping(
            "key.mcassistant_probe.settings", InputConstants.KEY_F8, "key.categories.misc");
    private final KeyMapping askKey = new KeyMapping("key.mcassistant_probe.ask", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_PERIOD, "key.categories.misc");
    private final KeyMapping terminalKey = new KeyMapping("key.mcassistant_probe.terminal", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_COMMA, "key.categories.misc");
    private final Map<String, String> conflicts = new HashMap<>();
    private boolean noticeShown, checkKeys;

    public AssistantProbe(IEventBus modEventBus) {
        ChatCmdBridge.register(modEventBus, ModList.get().isLoaded(ChatCmdBridge.STANDALONE_MOD_ID));
        this.runtime = AssistantRuntime.createDefault();
        this.toolbar = new ChatToolbar(runtime);
        modEventBus.addListener(this::registerKeys);
        NeoForge.EVENT_BUS.addListener(this::registerCommands);
        NeoForge.EVENT_BUS.addListener(this::onTick);
        NeoForge.EVENT_BUS.addListener(this::onLogin);
        NeoForge.EVENT_BUS.addListener(this::onLogout);
        NeoForge.EVENT_BUS.addListener(this::onClone);
        NeoForge.EVENT_BUS.addListener(this::onRecipesUpdated);
        NeoForge.EVENT_BUS.addListener(toolbar::install);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, AssistantProbe::colorReceivedChat);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, AssistantProbe::colorHostedChat);
    }

    private void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(settingsKey);
        event.register(askKey);
        event.register(terminalKey);
    }

    private void registerCommands(RegisterClientCommandsEvent event) {
        new ProbeSession(runtime).register(event.getDispatcher());
    }

    private void onTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        Messages.setLanguage(minecraft.getLanguageManager().getSelected());
        if (minecraft.screen != null) checkKeys = true;
        else if (checkKeys && minecraft.player != null && minecraft.level != null) {
            checkKeys = false;
            checkBindings(minecraft);
        }
        while (askKey.consumeClick()) {
            if (minecraft.screen == null && minecraft.player != null && minecraft.level != null) {
                checkBindings(minecraft);
                // Supply the prefix directly to vanilla. No synthetic keys, clipboard or IME changes.
                if (!conflicts.containsKey(askKey.getName())) minecraft.setScreen(new ChatScreen(ShortcutCheck.DRAFT));
            }
        }
        while (terminalKey.consumeClick()) {
            if (minecraft.screen == null && minecraft.player != null && minecraft.level != null) {
                checkBindings(minecraft);
                if (!conflicts.containsKey(terminalKey.getName())) runtime.openTerminal(null);
            }
        }
        while (settingsKey.consumeClick()) {
            if (minecraft.screen == null) {
                minecraft.setScreen(new SettingsScreen(runtime));
            }
        }
        if (!noticeShown && !runtime.startupNotice().isEmpty() && minecraft.gui != null) {
            noticeShown = true;
            minecraft.gui.getChat().addMessage(Component.literal("[AI] " + runtime.startupNotice()));
        }
    }

    private void checkBindings(Minecraft game) {
        var bindings = Arrays.stream(game.options.keyMappings)
                .map(key -> new ShortcutCheck.Binding(key.getName(), key.getKey().getName())).toList();
        for (var key : java.util.List.of(askKey, terminalKey)) {
            var result = ShortcutCheck.inspect(key.getName(), key.getKey().getName(), bindings);
            if (!result.blocked()) {
                conflicts.remove(key.getName());
                continue;
            }
            String signature = key.getKey().getName() + result.conflicts() + result.suggestion();
            if (signature.equals(conflicts.put(key.getName(), signature))) continue;
            String others = result.conflicts().stream().limit(3).map(name -> Component.translatable(name).getString())
                    .collect(Collectors.joining(Messages.tr("、", ", ")));
            String suggestion = result.suggestion().isBlank() ? Messages.tr("请在控制设置中更改键位。", "Rebind in Controls.")
                    : Messages.tr("建议在控制设置中改为 ", "Try this free key in Controls: ")
                    + InputConstants.getKey(result.suggestion()).getDisplayName().getString();
            String text = "[AI] " + Component.translatable(key.getName()).getString()
                    + " (" + key.getTranslatedKeyMessage().getString() + ")" + Messages.tr(" 与 ", " conflicts with ")
                    + others + Messages.tr(" 冲突，已暂停此快捷键。", ". Shortcut paused. ") + suggestion;
            game.gui.getChat().addMessage(Component.literal(text).withStyle(net.minecraft.ChatFormatting.GOLD));
        }
    }

    private static void colorReceivedChat(ClientChatReceivedEvent.Player event) {
        event.setMessage(chatDisplay(event.getPlayerChatMessage().signedContent(), event.getMessage()));
    }

    private static void colorHostedChat(ServerChatEvent event) {
        event.setMessage(chatDisplay(event.getRawText(), event.getMessage()));
    }

    static Component chatDisplay(String text, Component displayedMessage) {
        if (REPLY_PREFIX.matcher(text).lookingAt()) {
            return displayedMessage.copy().withStyle(style -> style.withColor(REPLY_BLUE));
        }
        if (QUESTION_PREFIX.matcher(text).lookingAt()) {
            return displayedMessage.copy().withStyle(style -> style.withColor(QUESTION_GOLD));
        }
        return displayedMessage;
    }

    private void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        checkKeys = true;
        conflicts.clear();
        runtime.resetSession();
    }

    private void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        conflicts.clear();
        checkKeys = false;
        runtime.resetSession();
    }

    private void onClone(ClientPlayerNetworkEvent.Clone event) {
        runtime.onPlayerReplaced();
    }

    private void onRecipesUpdated(RecipesUpdatedEvent event) {
        runtime.invalidateLocalData();
        // An open guide holds a snapshot of the old recipes and their ingredients.
        Minecraft game = Minecraft.getInstance();
        if (game.screen instanceof GuidePanel) game.setScreen(null);
    }
}

package mcassistant.probe;

import com.mojang.blaze3d.platform.InputConstants;
import mcassistant.chatcmd.ChatCmdBridge;
import mcassistant.core.Messages;
import mcassistant.ui.ChatToolbar;
import mcassistant.ui.CraftingScreen;
import mcassistant.ui.ProcessScreen;
import mcassistant.ui.RecipeSearchScreen;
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
    private boolean noticeShown;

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
        runtime.resetSession();
    }

    private void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        runtime.resetSession();
    }

    private void onClone(ClientPlayerNetworkEvent.Clone event) {
        runtime.onPlayerReplaced();
    }

    private void onRecipesUpdated(RecipesUpdatedEvent event) {
        runtime.invalidateLocalData();
        // An open guide holds a snapshot of the old recipes and their ingredients.
        Minecraft game = Minecraft.getInstance();
        if (game.screen instanceof CraftingScreen || game.screen instanceof ProcessScreen
                || game.screen instanceof RecipeSearchScreen) game.setScreen(null);
    }
}

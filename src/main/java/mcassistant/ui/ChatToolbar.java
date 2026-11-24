package mcassistant.ui;

import mcassistant.probe.AssistantRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * 聊天框上方的紧凑入口：只在原版聊天界面里添按钮，不接管输入、不改原版快捷键。
 * 关闭聊天界面时按钮随之消失（控件属于该界面）。
 */
public final class ChatToolbar {
    private static final int BUTTON_HEIGHT = 18;
    private static final int GAP = 6;
    private static final int SHARE_WIDTH = 86;
    private static final int SEARCH_WIDTH = 86;
    private static final int SETTINGS_WIDTH = 56;

    private final AssistantRuntime runtime;

    public ChatToolbar(AssistantRuntime runtime) {
        this.runtime = runtime;
    }

    public void install(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (!(screen instanceof ChatScreen chat)) {
            return;
        }
        EditBox input = findInput(chat);
        if (input == null) {
            return;
        }
        int total = SHARE_WIDTH + SEARCH_WIDTH + SETTINGS_WIDTH + 2 * GAP;
        int x = Math.max(4, Math.min(input.getX() + input.getWidth() - total, chat.width - total - 4));
        int y = Math.max(2, input.getY() - BUTTON_HEIGHT - 4);
        var engine = runtime.engine();
        var searchFlow = runtime.searchFlow();
        Button share = Button.builder(shareLabel(engine.publicAnswers()), button -> {
            boolean enabled = !engine.publicAnswers();
            engine.setPublicAnswers(enabled);
            if (!enabled) {
                searchFlow.stopSharing();
            }
            button.setMessage(shareLabel(enabled));
            restoreInputFocus(chat, input);
        }).bounds(x, y, SHARE_WIDTH, BUTTON_HEIGHT)
          .tooltip(Tooltip.create(Component.literal(
                  "开启后，联机玩家能看到问题和回答。关闭时只在本机显示，模型问答仍向模型服务发送问题。")))
          .build();
        int searchX = x + SHARE_WIDTH + GAP;
        Button search = new Button(searchX, y, SEARCH_WIDTH, BUTTON_HEIGHT, searchLabel(searchFlow.enabled()),
                button -> {
                    boolean enabled = !searchFlow.enabled();
                    searchFlow.setEnabled(enabled);
                    button.setMessage(searchLabel(enabled));
                    restoreInputFocus(chat, input);
                }, narration -> narration.get()) {
            // 聊天框的 Tab 和回车留给补全与提交。
            @Override
            public ComponentPath nextFocusPath(FocusNavigationEvent event) {
                return null;
            }

            @Override
            public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
                return false;
            }
        };
        search.setTooltip(Tooltip.create(Component.literal(
                "开启后，下一条 /ds 提问会向 DeepSeek 发送一次搜索词，提交后自动关闭。")));
        Button settings = Button.builder(Component.literal("设置"), button ->
                Minecraft.getInstance().setScreen(new SettingsScreen(runtime)))
                .bounds(searchX + SEARCH_WIDTH + GAP, y, SETTINGS_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.literal("打开本机设置（F8）")))
                .build();
        event.addListener(share);
        event.addListener(search);
        event.addListener(settings);
    }

    private static Component shareLabel(boolean enabled) {
        return Component.literal(enabled ? "公开问答：开" : "公开问答：关");
    }

    private static Component searchLabel(boolean enabled) {
        return Component.literal(enabled ? "联网搜索：开" : "联网搜索：关");
    }

    private static void restoreInputFocus(ChatScreen chat, EditBox input) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.tell(() -> {
            if (minecraft.screen == chat) {
                chat.setFocused(input);
            }
        });
    }

    private static EditBox findInput(Screen screen) {
        for (var child : screen.children()) {
            if (child instanceof EditBox box) {
                return box;
            }
        }
        return null;
    }
}

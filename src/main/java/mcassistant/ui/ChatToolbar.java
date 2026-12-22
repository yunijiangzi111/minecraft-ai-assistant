package mcassistant.ui;

import static mcassistant.ui.UiText.tr;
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
    private static final int RECIPES_WIDTH = 54;
    private static final int TERMINAL_WIDTH = 58;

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
        Button share = chatButton(x, y, SHARE_WIDTH, shareLabel(engine.publicAnswers()), button -> {
            boolean enabled = !engine.publicAnswers();
            runtime.setPublicAnswers(enabled);
            button.setMessage(shareLabel(enabled));
            restoreInputFocus(chat, input);
        });
        share.setTooltip(Tooltip.create(Component.literal(
                tr("开启后走游戏的普通聊天，其他玩家无需安装 AI 助手。每次重新联机时默认关闭。", "Share questions and replies in game chat. Turns off when you reconnect."))));
        int searchX = x + SHARE_WIDTH + GAP;
        Button search = chatButton(searchX, y, SEARCH_WIDTH, searchLabel(searchFlow.enabled()),
                button -> {
                    boolean enabled = !searchFlow.enabled();
                    searchFlow.setEnabled(enabled);
                    button.setMessage(searchLabel(enabled));
                    restoreInputFocus(chat, input);
                });
        search.setTooltip(Tooltip.create(Component.literal(
                tr("下一条普通提问交给 DeepSeek 搜索，由命令对应的模型总结。两项服务可能分别计费。/ai local 仅本机查询。", "DeepSeek Search and model summaries may be billed separately. Use /ai local for a private offline lookup."))));
        Button settings = chatButton(searchX + SEARCH_WIDTH + GAP, y, SETTINGS_WIDTH,
                Component.literal(tr("设置", "Settings")), button -> Minecraft.getInstance().setScreen(new SettingsScreen(runtime)));
        settings.setTooltip(Tooltip.create(Component.literal(tr("打开本机设置（F8）", "Open settings (F8)"))));
        if (x >= RECIPES_WIDTH + GAP + 2) {
            Button recipes = chatButton(x - RECIPES_WIDTH - GAP, y, RECIPES_WIDTH, Component.literal(tr("配方", "Recipes")),
                    button -> runtime.openRecipes(input.getValue()));
            recipes.setTooltip(Tooltip.create(Component.literal(tr("本机查看合成图解和用途", "Browse crafting and uses locally"))));
            event.addListener(recipes);
        }
        int terminalX = x - RECIPES_WIDTH - TERMINAL_WIDTH - 2 * GAP;
        int terminalY = y;
        if (terminalX < 3) {
            terminalX = Math.max(4, x);
            terminalY = y - BUTTON_HEIGHT - 2;
        }
        if (terminalY >= 2) {
            Button terminal = chatButton(terminalX, terminalY, TERMINAL_WIDTH, Component.literal(tr("终端", "Terminal")),
                    b -> runtime.openTerminal(input.getValue()));
            terminal.setTooltip(Tooltip.create(Component.literal(tr("配方、方案、背包、地图与记录", "Plans, packs, maps and history"))));
            event.addListener(terminal);
        }
        event.addListener(share);
        event.addListener(search);
        event.addListener(settings);
    }

    private static Button chatButton(int x, int y, int width, Component label, Button.OnPress onPress) {
        return new Button(x, y, width, BUTTON_HEIGHT, label, onPress, narration -> narration.get()) {
            // 方向键、Tab 和回车留给聊天历史、补全与提交。
            @Override
            public ComponentPath nextFocusPath(FocusNavigationEvent event) {
                return null;
            }

            @Override
            public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
                return false;
            }
        };
    }

    private static Component shareLabel(boolean enabled) {
        return Component.literal(enabled ? tr("公开问答：开", "Public: on") : tr("公开问答：关", "Public: off"));
    }

    private static Component searchLabel(boolean enabled) {
        return Component.literal(enabled ? tr("联网搜索：开", "Search: on") : tr("联网搜索：关", "Search: off"));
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

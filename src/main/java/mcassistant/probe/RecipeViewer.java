package mcassistant.probe;

import static mcassistant.core.Messages.tr;

import mcassistant.core.local.LocalAnswer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** A viewer is registered only while its external runtime is available. No JEI types in this API. */
public final class RecipeViewer {
    @FunctionalInterface
    public interface Viewer {
        void open(ItemStack stack, boolean uses);
    }

    private static volatile Viewer viewer;

    private RecipeViewer() {}

    public static void register(Viewer hook) {
        viewer = hook;
    }

    public static boolean available() {
        return viewer != null;
    }

    public static void open(ItemStack stack, boolean uses) {
        var game = Minecraft.getInstance();
        var before = game.screen;
        var hook = viewer;
        if (hook != null && !stack.isEmpty()) {
            try {
                hook.open(stack.copy(), uses);
                if (game.screen != before) return;
            } catch (RuntimeException | LinkageError ignored) {
                // JEI may be reloading or the installed API may differ from the compile-time version.
            }
        }
        game.gui.getChat().addMessage(Component.literal(tr("[AI 本地] JEI 没有打开可用页面。",
                "[AI Local] No JEI page opened.")));
    }

    static LocalAnswer fromChat(Item item, boolean uses) {
        var game = Minecraft.getInstance();
        var level = game.level;
        if (!available()) return LocalAnswer.unavailable(tr("JEI 未安装或尚未就绪。", "JEI is absent or not ready."));
        ItemStack stack;
        try {
            stack = item.getDefaultInstance();
        } catch (RuntimeException e) {
            return LocalAnswer.unavailable(tr("无法读取默认物品。", "Default item unavailable."));
        }
        game.tell(() -> {
            if (game.level == level && game.player != null && (game.screen == null || game.screen instanceof ChatScreen))
                open(stack, uses);
        });
        return LocalAnswer.of(List.of((uses ? tr("JEI 用途  ", "JEI uses  ") : tr("JEI 配方  ", "JEI recipes  "))
                + LocalKnowledge.displayName(item)));
    }
}

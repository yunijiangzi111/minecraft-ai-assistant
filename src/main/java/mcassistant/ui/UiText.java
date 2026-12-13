package mcassistant.ui;

import net.minecraft.client.Minecraft;

public final class UiText {
    private UiText() {}

    public static boolean english() {
        return !Minecraft.getInstance().getLanguageManager().getSelected().startsWith("zh_");
    }

    public static String tr(String chinese, String english) {
        return english() ? english : chinese;
    }
}

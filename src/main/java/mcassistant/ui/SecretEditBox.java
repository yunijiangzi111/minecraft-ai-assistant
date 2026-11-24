package mcassistant.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Keeps the editing buffer out of the renderer, including modded text renderers. */
final class SecretEditBox extends EditBox {
    private final EditBox display;
    private int selectionEnd;

    SecretEditBox(Font font, int x, int y, int width, int height, Component label) {
        super(font, x, y, width, height, label);
        display = new EditBox(font, x, y, width, height, label);
        setMaxLength(512);
        display.setMaxLength(512);
    }

    @Override
    public void setHint(Component hint) {
        display.setHint(hint);
    }

    @Override
    public void setHighlightPos(int position) {
        super.setHighlightPos(position);
        selectionEnd = Math.clamp(position, 0, getValue().length());
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        syncDisplay();
        display.onClick(mouseX, mouseY);
        moveCursorTo(display.getCursorPosition(), Screen.hasShiftDown());
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (canConsumeInput()) {
            if (Screen.isCut(keyCode)) {
                insertText("");
                return true;
            }
            if (Screen.isCopy(keyCode)) {
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        syncDisplay();
        display.renderWidget(graphics, mouseX, mouseY, delta);
    }

    private void syncDisplay() {
        display.setY(getY());
        if (display.isFocused() != isFocused()) {
            display.setFocused(isFocused());
        }
        int length = getValue().length();
        if (display.getValue().length() != length) {
            display.setValue("•".repeat(length));
        }
        if (display.getCursorPosition() != getCursorPosition()) {
            display.setCursorPosition(getCursorPosition());
        }
        display.setHighlightPos(selectionEnd);
    }

    @Override
    protected MutableComponent createNarrationMessage() {
        return getMessage().copy();
    }
}

package mcassistant.ui;

import mcassistant.probe.AssistantRuntime;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.Arrays;
import java.util.List;

public final class SettingsScreen extends Screen {
    private static final String PROVIDER = "DeepSeek";
    private static final String ENDPOINT = "https://api.deepseek.com/chat/completions";
    private static final int MAX_FORM_WIDTH = 300;
    private static final int SIDE_MARGIN = 12;
    private static final int FIELD_HEIGHT = 20;
    private static final int LABEL_GAP = 3;
    private static final int ROW_GAP = 4;
    private static final int BUTTON_GAP = 6;
    private static final int SECTION_GAP = 8;
    private static final int OPTION_GAP = 2;
    private static final int LABEL_COLOR = 0xE0E0E0;

    private final AssistantRuntime runtime;
    private DeepSeekModel selectedModel;
    private Menu openMenu = Menu.NONE;
    private Button providerButton;
    private Button modelButton;
    private List<Button> providerOptions;
    private List<Button> modelOptions;
    private SecretEditBox keyBox;
    private SecretEditBox searchKeyBox;
    private Button saveButton;
    private Button deleteButton;
    private Button searchSaveButton;
    private Button searchDeleteButton;
    private Button closeButton;
    private int titleY;
    private String status = "";

    public SettingsScreen(AssistantRuntime runtime) {
        super(Component.literal("Minecraft AI Assistant 设置"));
        this.runtime = runtime;
        runtime.searchFlow().invalidate();
        selectedModel = "deepseek-v4-pro".equals(runtime.settings().model()) ? DeepSeekModel.PRO : DeepSeekModel.FLASH;
    }

    @Override
    protected void init() {
        String draftKey = keyBox == null ? "" : keyBox.getValue();
        String draftSearchKey = searchKeyBox == null ? "" : searchKeyBox.getValue();
        int formWidth = Math.max(1, Math.min(MAX_FORM_WIDTH, width - 2 * SIDE_MARGIN));
        int left = (width - formWidth) / 2;
        int optionWidth = Math.max(1, formWidth - 2 * BUTTON_GAP);

        providerButton = addRenderableWidget(Button.builder(Component.literal(PROVIDER),
                button -> setMenu(openMenu == Menu.PROVIDER ? Menu.NONE : Menu.PROVIDER))
                .bounds(left, 0, formWidth, FIELD_HEIGHT).build());
        providerOptions = List.of(addRenderableWidget(Button.builder(Component.literal(PROVIDER + " 官方"),
                button -> setMenu(Menu.NONE))
                .bounds(left + BUTTON_GAP, 0, optionWidth, FIELD_HEIGHT).build()));

        modelButton = addRenderableWidget(Button.builder(Component.literal(selectedModel.label),
                button -> setMenu(openMenu == Menu.MODEL ? Menu.NONE : Menu.MODEL))
                .bounds(left, 0, formWidth, FIELD_HEIGHT).build());
        modelOptions = Arrays.stream(DeepSeekModel.values())
                .map(model -> addRenderableWidget(Button.builder(Component.literal(model.label), button -> {
                    selectedModel = model;
                    setMenu(Menu.NONE);
                }).bounds(left + BUTTON_GAP, 0, optionWidth, FIELD_HEIGHT).build()))
                .toList();

        keyBox = addRenderableWidget(new SecretEditBox(font, left, 0, formWidth, FIELD_HEIGHT, Component.literal("API Key")));
        keyBox.setValue(draftKey);
        updateKeyHint();

        searchKeyBox = addRenderableWidget(new SecretEditBox(font, left, 0, formWidth, FIELD_HEIGHT, Component.literal("搜索 Key")));
        searchKeyBox.setValue(draftSearchKey);
        updateSearchHint();

        int buttonWidth = Math.max(1, (formWidth - 2 * BUTTON_GAP) / 3);
        int deleteX = left + buttonWidth + BUTTON_GAP;
        int closeX = deleteX + buttonWidth + BUTTON_GAP;
        saveButton = addRenderableWidget(Button.builder(Component.literal("保存并绑定"), button -> save())
                .bounds(left, 0, buttonWidth, FIELD_HEIGHT).build());
        deleteButton = addRenderableWidget(Button.builder(Component.literal("删除已存 Key"), button -> deleteKey())
                .bounds(deleteX, 0, buttonWidth, FIELD_HEIGHT).build());
        closeButton = addRenderableWidget(Button.builder(Component.literal("关闭"), button -> onClose())
                .bounds(closeX, 0, Math.max(1, left + formWidth - closeX), FIELD_HEIGHT).build());

        int halfWidth = Math.max(1, (formWidth - BUTTON_GAP) / 2);
        searchSaveButton = addRenderableWidget(Button.builder(Component.literal("保存搜索 Key"), button -> saveSearchKey())
                .bounds(left, 0, halfWidth, FIELD_HEIGHT).build());
        searchDeleteButton = addRenderableWidget(Button.builder(Component.literal("删除搜索 Key"), button -> deleteSearchKey())
                .bounds(left + halfWidth + BUTTON_GAP, 0, Math.max(1, formWidth - halfWidth - BUTTON_GAP), FIELD_HEIGHT).build());
        setMenu(openMenu);
    }

    private void setMenu(Menu menu) {
        openMenu = menu;
        providerButton.setMessage(Component.literal(PROVIDER + (menu == Menu.PROVIDER ? "  ▴" : "  ▾")));
        modelButton.setMessage(Component.literal(selectedModel.label + (menu == Menu.MODEL ? "  ▴" : "  ▾")));

        int labelHeight = font.lineHeight + LABEL_GAP;
        int fieldRowHeight = labelHeight + FIELD_HEIGHT;
        int controlsHeight = font.lineHeight + SECTION_GAP + 4 * fieldRowHeight
                + 3 * ROW_GAP + SECTION_GAP + 2 * FIELD_HEIGHT + BUTTON_GAP;
        int extraHeight = switch (menu) {
            case PROVIDER -> providerOptions.size() * (FIELD_HEIGHT + OPTION_GAP);
            case MODEL -> modelOptions.size() * (FIELD_HEIGHT + OPTION_GAP);
            case NONE -> SECTION_GAP + 6 * (font.lineHeight + 2);
        };
        titleY = Math.max(4, (height - controlsHeight - extraHeight) / 2);

        providerButton.setY(titleY + font.lineHeight + SECTION_GAP + labelHeight);
        int providerBottom = positionOptions(providerOptions, menu == Menu.PROVIDER, providerButton.getBottom());
        modelButton.setY(providerBottom + ROW_GAP + labelHeight);
        int modelBottom = positionOptions(modelOptions, menu == Menu.MODEL, modelButton.getBottom());
        keyBox.setY(modelBottom + ROW_GAP + labelHeight);
        searchKeyBox.setY(keyBox.getBottom() + ROW_GAP + labelHeight);
        int buttonY = searchKeyBox.getBottom() + SECTION_GAP;
        saveButton.setY(buttonY);
        deleteButton.setY(buttonY);
        closeButton.setY(buttonY);
        int searchButtonY = buttonY + FIELD_HEIGHT + BUTTON_GAP;
        searchSaveButton.setY(searchButtonY);
        searchDeleteButton.setY(searchButtonY);
    }

    private static int positionOptions(List<Button> options, boolean expanded, int bottom) {
        for (Button option : options) {
            option.visible = expanded;
            option.active = expanded;
            if (expanded) {
                option.setY(bottom + OPTION_GAP);
                bottom = option.getBottom();
            }
        }
        return bottom;
    }

    private void save() {
        AssistantRuntime.SaveResult result = runtime.saveSettings(ENDPOINT, selectedModel.id, keyBox.getValue());
        status = result.message();
        if (result.ok()) {
            keyBox.setValue("");
        }
        updateKeyHint();
        setMenu(Menu.NONE);
    }

    private void deleteKey() {
        status = runtime.deleteKey().message();
        updateKeyHint();
        setMenu(Menu.NONE);
    }

    private void saveSearchKey() {
        AssistantRuntime.SaveResult result = runtime.saveSearchKey(searchKeyBox.getValue());
        status = result.message();
        if (result.ok()) {
            searchKeyBox.setValue("");
        }
        updateSearchHint();
        setMenu(Menu.NONE);
    }

    private void deleteSearchKey() {
        status = runtime.deleteSearchKey().message();
        updateSearchHint();
        setMenu(Menu.NONE);
    }

    private boolean hasPresetKey() {
        return ENDPOINT.equals(runtime.settings().endpoint()) && runtime.hasBoundKey();
    }

    private void updateKeyHint() {
        keyBox.setHint(Component.literal(hasPresetKey() ? "留空可沿用已绑定的 Key" : "输入 DeepSeek API Key"));
    }

    private void updateSearchHint() {
        searchKeyBox.setHint(Component.literal(runtime.hasSearchKey()
                ? "留空可沿用已绑定的搜索 Key"
                : "可选：用于聊天框的「联网搜索」"));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, titleY, 0xFFFFFF);
        drawLabel(graphics, providerButton, "模型服务商");
        drawLabel(graphics, modelButton, "模型");
        drawLabel(graphics, keyBox, "API Key · " + (hasPresetKey() ? "已绑定" : "待绑定"));
        drawLabel(graphics, searchKeyBox, "搜索 Key · " + (runtime.hasSearchKey() ? "已绑定" : "未绑定"));

        if (openMenu == Menu.NONE) {
            int y = searchDeleteButton.getBottom() + SECTION_GAP;
            y = drawFooterText(graphics, status, y, 0x66CCFF);
            y = drawFooterText(graphics, runtime.notice(), y, 0xFFAA00);
            y = drawFooterText(graphics, "接口地址已预设。两把 Key 由 Windows 凭据管理器分开保存。", y, LABEL_COLOR);
            y = drawFooterText(graphics, "聊天框可切换问答公开。模型问答会发送给模型服务。", y, LABEL_COLOR);
            drawFooterText(graphics, "本地数据与本地预设不消耗任何额度。", y, LABEL_COLOR);
        }
    }

    private void drawLabel(GuiGraphics graphics, AbstractWidget field, String text) {
        graphics.drawString(font, text, field.getX(), field.getY() - font.lineHeight - LABEL_GAP, LABEL_COLOR);
    }

    private int drawFooterText(GuiGraphics graphics, String text, int y, int color) {
        if (text.isEmpty()) {
            return y;
        }
        for (FormattedCharSequence line : font.split(Component.literal(text), providerButton.getWidth())) {
            graphics.drawString(font, line, providerButton.getX(), y, color);
            y += font.lineHeight + 2;
        }
        return y;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private enum Menu {
        NONE, PROVIDER, MODEL
    }

    private enum DeepSeekModel {
        FLASH("DeepSeek V4.1 Flash", "deepseek-flash"),
        PRO("DeepSeek V4 Pro", "deepseek-v4-pro");

        final String label;
        final String id;

        DeepSeekModel(String label, String id) {
            this.label = label;
            this.id = id;
        }
    }
}

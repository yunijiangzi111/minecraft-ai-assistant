package mcassistant.ui;

import mcassistant.core.AssistantSettings;
import mcassistant.core.ModelProvider;
import mcassistant.probe.AssistantRuntime;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** 未保存的 Key 只属于当前页和当前地址。切页、修改地址时立即清空。 */
public final class SettingsScreen extends Screen {
    private final AssistantRuntime runtime;
    private ModelProvider provider;
    private boolean search;
    private String status = "";
    private String address;
    private String model;
    private SecretEditBox key;
    private Button delete;
    private boolean confirming;
    private int x, y, w;

    public SettingsScreen(AssistantRuntime runtime) {
        super(Component.literal("Minecraft AI 助手"));
        this.runtime = runtime;
        runtime.searchFlow().invalidate();
        select(ModelProvider.of(runtime.settings().endpoint()));
    }

    private void select(ModelProvider next) {
        provider = next;
        search = next == null;
        AssistantSettings saved = search ? AssistantSettings.EMPTY : runtime.savedModel(next);
        address = saved.endpoint();
        model = saved.model();
        status = "";
        confirming = false;
        if (key != null) {
            key.setValue("");
            rebuildWidgets();
        }
    }

    private Button button(String text, int left, int top, int width, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(text), b -> action.run())
                .bounds(left, top, width, 20).build());
    }

    @Override
    protected void init() {
        String draft = key == null ? "" : key.getValue();
        w = Math.min(360, width - 16);
        x = (width - w) / 2;
        y = Math.max(3, (height - 228) / 2);
        ModelProvider[] choices = ModelProvider.values();
        int tab = (w + 3) / (choices.length + 1);
        for (ModelProvider choice : choices) {
            button(choice.label, x + tab * choice.ordinal(), y + 16, tab - 3,
                    () -> select(choice)).active = choice != provider;
        }
        button("搜索", x + tab * choices.length, y + 16, w - tab * choices.length,
                () -> select(null)).active = !search;

        if (!search) {
            EditBox id = addRenderableWidget(new EditBox(font, x, y + 92, w, 20, Component.literal("模型 ID")));
            id.setMaxLength(AssistantSettings.MAX_MODEL_CHARS);
            id.setHint(Component.literal("输入服务商提供的模型 ID"));
            id.setValue(model);
            id.setResponder(value -> { model = value; clearStatus(); });
            if (provider == ModelProvider.CUSTOM) {
                EditBox url = addRenderableWidget(new EditBox(font, x, y + 54, w, 20, Component.literal("完整 HTTPS 地址")));
                url.setMaxLength(AssistantSettings.MAX_ENDPOINT_CHARS);
                url.setHint(Component.literal("https://example.com/v1/chat/completions"));
                url.setValue(address);
                url.setResponder(value -> {
                    address = value;
                    key.setValue("");
                    clearStatus();
                    updateBinding();
                });
            } else {
                int part = (w + 4) / provider.models.size();
                for (int i = 0; i < provider.models.size(); i++) {
                    String preset = provider.models.get(i);
                    button(preset, x + part * i, y + 54, part - 4, () -> id.setValue(preset));
                }
            }
        }

        key = addRenderableWidget(new SecretEditBox(font, x, y + 130, w, 20, Component.literal("API Key")));
        key.setValue(draft);
        key.setResponder(value -> clearStatus());
        int third = (w + 4) / 3;
        button(search ? "保存搜索 Key" : "保存并使用", x, y + 157, third - 4, this::save);
        delete = button("删除 Key", x + third, y + 157, third - 4, this::deleteKey);
        button("关闭", x + third * 2, y + 157, w - third * 2, this::onClose);
        updateBinding();
    }

    private void clearStatus() {
        status = "";
        confirming = false;
        delete.setMessage(Component.literal("删除 Key"));
    }

    private void updateBinding() {
        boolean bound = search ? runtime.hasSearchKey() : runtime.hasKeyFor(address);
        delete.active = bound;
        key.setHint(Component.literal(bound ? (search ? "已绑定，输入新 Key 可替换" : "已绑定，留空沿用此接口的 Key")
                : "输入" + (search ? " DeepSeek Search" : " " + provider.label) + " API Key"));
    }

    private void save() {
        clearStatus();
        AssistantRuntime.SaveResult result = search ? runtime.saveSearchKey(key.getValue())
                : runtime.saveSettings(address, model, key.getValue());
        if (result.ok()) {
            key.setValue("");
            if (!search) select(ModelProvider.of(runtime.settings().endpoint()));
        }
        status = result.ok() && !search && runtime.notice().isEmpty()
                ? "已保存并启用。/ai 和 /ds 都使用当前模型。" : result.message();
        updateBinding();
    }

    private void deleteKey() {
        if (!confirming) {
            confirming = true;
            delete.setMessage(Component.literal("确认删除"));
            status = "再次点击将删除此页对应的 Key。";
            return;
        }
        AssistantRuntime.SaveResult result = search ? runtime.deleteSearchKey() : runtime.deleteKey(address);
        key.setValue("");
        clearStatus();
        status = result.message();
        updateBinding();
    }

    private void label(GuiGraphics g, String text, int offset, int color) {
        g.drawString(font, font.plainSubstrByWidth(text, w), x, y + offset, color);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        label(g, runtime.modelStatus(), 0, 0x89DDFF);
        if (search) {
            label(g, "可选服务 · DeepSeek Search", 48, 0xFFFFFF);
            label(g, "开启联网搜索后，下一次提问会发送给 DeepSeek。", 66, 0xDDDDDD);
            label(g, "已配置模型时，搜索结果会交给当前模型总结。", 81, 0xDDDDDD);
            label(g, "搜索 Key 与模型 Key 分开保存。", 96, 0xDDDDDD);
        } else {
            label(g, switch (provider) {
                case CUSTOM -> "完整 HTTPS 地址 · Chat Completions 兼容接口";
                case QWEN -> "阿里云百炼（北京） · 选择预设或编辑下方 ID";
                case KIMI -> "月之暗面（中国） · 选择预设或编辑下方 ID";
                case DEEPSEEK -> "DeepSeek · 选择预设或编辑下方 ID";
            }, 41, 0xFFFFFF);
            label(g, "模型 ID", 79, 0xDDDDDD);
        }
        label(g, search ? "搜索 API Key" : provider.label + " API Key", 117, 0xDDDDDD);
        String info = !status.isEmpty() ? status : !runtime.notice().isEmpty() ? runtime.notice()
                : provider == ModelProvider.CUSTOM ? "仅填写可信地址。问题和密钥会发送到该地址。"
                : "切页不会切换模型。保存后生效，服务商可能收取费用。";
        int row = 185;
        for (var line : font.split(Component.literal(info), w)) {
            if (y + row + font.lineHeight > height) break;
            g.drawString(font, line, x, y + row, 0xFFCE80);
            row += font.lineHeight + 2;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

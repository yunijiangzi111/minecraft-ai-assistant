package mcassistant.ui;

import static mcassistant.ui.UiText.tr;
import static mcassistant.ui.UiText.english;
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
    private boolean choosing;
    private String status = "";
    private String address;
    private String model;
    private SecretEditBox key;
    private Button delete;
    private boolean confirming;
    private int x, y, w;

    public SettingsScreen(AssistantRuntime runtime) {
        super(Component.literal(tr("Minecraft AI 助手", "Minecraft AI Assistant")));
        this.runtime = runtime;
        runtime.searchFlow().invalidate();
        select(ModelProvider.of(runtime.settings().endpoint()));
    }

    private void select(ModelProvider next) {
        choosing = false;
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
        if (choosing) {
            int half = (w + 4) / 2;
            ModelProvider[] choices = ModelProvider.values();
            for (int i = 0; i < choices.length; i++) {
                ModelProvider choice = choices[i];
                button(choice.displayName(english()), x + (i % 2) * half, y + 18 + (i / 2) * 23,
                        half - 4, () -> select(choice));
            }
            button(tr("返回", "Back"), x, y + 18 + ((choices.length + 1) / 2) * 23, w, () -> {
                choosing = false;
                rebuildWidgets();
            });
            return;
        }
        String name = search ? tr("选择模型服务商", "Choose provider")
                : tr("服务商 · ", "Provider · ") + provider.displayName(english());
        button(name + "  ▾", x, y + 16, w - 90, () -> {
            clearStatus();
            choosing = true;
            rebuildWidgets();
        });
        button(tr("联网搜索", "Web search"), x + w - 86, y + 16, 86,
                () -> select(null)).active = !search;

        if (!search) {
            EditBox id = addRenderableWidget(new EditBox(font, x, y + 92, w, 20, Component.literal(tr("模型 ID", "Model ID"))));
            id.setMaxLength(AssistantSettings.MAX_MODEL_CHARS);
            id.setHint(Component.literal(tr("输入服务商提供的模型 ID", "Enter the model ID from your provider")));
            id.setValue(model);
            id.setResponder(value -> { model = value; clearStatus(); });
            if (provider == ModelProvider.CUSTOM) {
                EditBox url = addRenderableWidget(new EditBox(font, x, y + 54, w, 20, Component.literal(tr("完整 HTTPS 地址", "Full HTTPS URL"))));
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
        button(search ? tr("保存搜索 Key", "Save key") : tr("保存并使用", "Save & use"), x, y + 157, third - 4, this::save);
        delete = button(tr("删除 Key", "Delete key"), x + third, y + 157, third - 4, this::deleteKey);
        button(tr("关闭", "Close"), x + third * 2, y + 157, w - third * 2, this::onClose);
        updateBinding();
    }

    private void clearStatus() {
        status = "";
        confirming = false;
        delete.setMessage(Component.literal(tr("删除 Key", "Delete key")));
    }

    private void updateBinding() {
        boolean bound = search ? runtime.hasSearchKey() : runtime.hasKeyFor(address);
        delete.active = bound;
        key.setHint(Component.literal(bound ? (search ? tr("已绑定，输入新 Key 可替换", "Saved. Type a new key to replace it.") : tr("已绑定，留空沿用此接口的 Key", "Saved. Leave blank to reuse this key."))
                : tr("输入", "Enter") + (search ? " DeepSeek Search" : " " + provider.displayName(english())) + " API Key"));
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
        if (english()) {
            if (result.ok()) {
                status = search ? "Search key saved." : "Saved. /ai and /ds use the selected model.";
                if (!runtime.notice().isEmpty()) status += " " + notice();
            } else if (!search && ModelProvider.endpointError(address) != null) {
                status = "Check the HTTPS endpoint. Never include credentials in the URL.";
            } else if (!search && AssistantSettings.modelError(model) != null) {
                status = "Enter a valid model ID without spaces or credentials.";
            } else if (key.getValue().isBlank()) {
                status = "Enter the API key for this endpoint.";
            } else {
                status = "Could not save. Check the key, endpoint and model ID.";
            }
        }
        updateBinding();
    }

    private String notice() {
        String note = runtime.notice();
        if (note.isEmpty() || !english()) return note;
        return note.contains("凭据") ? "Keys are kept in memory only for this session."
                : "Check your local settings and installed mods.";
    }

    private void deleteKey() {
        if (!confirming) {
            confirming = true;
            delete.setMessage(Component.literal(tr("确认删除", "Confirm")));
            status = tr("再次点击将删除此页对应的 Key。", "Click again to delete the key for this endpoint.");
            return;
        }
        AssistantRuntime.SaveResult result = search ? runtime.deleteSearchKey() : runtime.deleteKey(address);
        key.setValue("");
        clearStatus();
        status = english() ? (result.ok() ? "Key deleted." : "Could not confirm deletion.") : result.message();
        updateBinding();
    }

    private void label(GuiGraphics g, String text, int offset, int color) {
        g.drawString(font, font.plainSubstrByWidth(text, w), x, y + offset, color);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        if (choosing) {
            label(g, tr("选择模型服务商 · 保存后生效", "Choose a provider · Save to activate"), 0, 0x89DDFF);
            return;
        }
        label(g, runtime.modelStatus(), 0, 0x89DDFF);
        if (search) {
            label(g, tr("可选服务 · DeepSeek Search", "Optional · DeepSeek Search"), 48, 0xFFFFFF);
            label(g, tr("开启联网搜索后，下一次提问会发送给 DeepSeek。", "Web search sends your next question to DeepSeek."), 66, 0xDDDDDD);
            label(g, tr("已配置模型时，搜索结果会交给当前模型总结。", "Your active model can summarize the results."), 81, 0xDDDDDD);
            label(g, tr("搜索 Key 与模型 Key 分开保存。", "Search and model keys are stored separately."), 96, 0xDDDDDD);
        } else {
            String hint = switch (provider) {
                case CUSTOM -> tr("完整 HTTPS 地址 · Chat Completions 兼容接口", "Full HTTPS URL for Chat Completions");
                case DOUBAO -> tr("北京 · 选择预设或填写方舟接入点 ID（ep-…）", "Beijing · Select a model or enter an ep-… ID");
                case QWEN -> tr("百炼北京 · 选择预设或编辑下方 ID", "Bailian Beijing · Select or type a model ID");
                case KIMI -> tr("月之暗面（中国） · 选择预设或编辑下方 ID", "Moonshot China · Select or type a model ID");
                default -> java.net.URI.create(provider.endpoint).getHost()
                        + tr(" · 可编辑模型 ID", " · Editable model ID");
            };
            label(g, hint, 41, 0xFFFFFF);
            label(g, tr("模型 ID", "Model ID"), 79, 0xDDDDDD);
        }
        label(g, search ? tr("搜索 API Key", "Search API key") : provider.displayName(english()) + " API Key", 117, 0xDDDDDD);
        String info = !status.isEmpty() ? status : !notice().isEmpty() ? notice()
                : provider == ModelProvider.CUSTOM ? tr("仅填写可信地址。问题和密钥会发送到该地址。", "Only use a trusted URL. It receives your questions and key.")
                : tr("切页不会切换模型。保存后生效，服务商可能收取费用。", "Save to activate. Your provider may charge for API calls.");
        int row = 185;
        for (var line : font.split(Component.literal(info), w)) {
            if (y + row + font.lineHeight > height) break;
            g.drawString(font, line, x, y + row, 0xFFCE80);
            row += font.lineHeight + 2;
        }
    }

    @Override
    public void onClose() {
        if (choosing) {
            choosing = false;
            rebuildWidgets();
        } else {
            super.onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

package mcassistant.ui;

import static mcassistant.ui.UiText.tr;
import static mcassistant.ui.UiText.english;
import mcassistant.core.AssistantSettings;
import mcassistant.core.ModelProvider;
import mcassistant.core.Thinking;
import net.minecraft.client.gui.components.Tooltip;
import mcassistant.probe.AssistantRuntime;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** 未保存的 Key 只属于当前页和当前地址。切页、修改地址时立即清空。 */
public final class SettingsScreen extends Screen {
    private final AssistantRuntime runtime;
    private final Screen parent;
    private ModelProvider provider;
    private boolean search;
    private boolean choosing;
    private String status = "";
    private String address;
    private String model;
    private SecretEditBox key;
    private Button delete, effortButton;
    private EditBox modelField;
    private String effort = "";
    private String aiLabel, dsLabel;
    private boolean confirming;
    private int x, y, w;

    public SettingsScreen(AssistantRuntime runtime) { this(runtime, null); }

    public SettingsScreen(AssistantRuntime runtime, Screen parent) {
        super(Component.literal(tr("Minecraft AI 助手", "Minecraft AI Assistant")));
        this.runtime = runtime;
        this.parent = parent;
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
        effort = saved.effort();
        aiLabel = "/ai  ·  " + runtime.configuredId("ai");
        dsLabel = "/ds  ·  " + runtime.configuredId("ds");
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
        w = Math.min(406, width - 32);
        x = (width - w) / 2;
        y = Math.max(8, (height - 218) / 2);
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
        button(name + "  ▼", x, y + 28, w - 90, () -> {
            clearStatus();
            key.setValue("");
            choosing = true;
            rebuildWidgets();
        });
        button(tr("联网搜索", "Web search"), x + w - 86, y + 28, 86,
                () -> select(null)).active = !search;

        if (!search) {
            modelField = addRenderableWidget(new EditBox(font, x, y + 90, w, 20, Component.literal(tr("模型 ID", "Model ID"))));
            EditBox id = modelField;
            id.setMaxLength(AssistantSettings.MAX_MODEL_CHARS);
            id.setHint(Component.literal(tr("输入服务商提供的模型 ID", "Enter the model ID from your provider")));
            id.setValue(model);
            effortButton = button("", x + w - 93, y + 90, 93, this::cycleEffort);
            id.setResponder(value -> {
                if (!model.equals(value)) effort = "";
                model = value;
                clearStatus();
                updateEffort();
            });
            updateEffort();
            if (provider == ModelProvider.CUSTOM) {
                EditBox url = addRenderableWidget(new EditBox(font, x, y + 52, w, 20, Component.literal(tr("完整 HTTPS 地址", "Full HTTPS URL"))));
                url.setMaxLength(AssistantSettings.MAX_ENDPOINT_CHARS);
                url.setHint(Component.literal("https://example.com/v1/chat/completions"));
                url.setValue(address);
                url.setResponder(value -> {
                    address = value;
                    effort = "";
                    updateEffort();
                    key.setValue("");
                    clearStatus();
                    updateBinding();
                });
            } else {
                int part = (w + 4) / provider.models.size();
                for (int i = 0; i < provider.models.size(); i++) {
                    String preset = provider.models.get(i);
                    button(preset, x + part * i, y + 52, part - 4, () -> id.setValue(preset));
                }
            }
        }

        key = addRenderableWidget(new SecretEditBox(font, x, y + 130, w, 20, Component.literal("API Key")));
        key.setValue(draft);
        key.setResponder(value -> clearStatus());
        boolean separate = !search && provider == ModelProvider.DEEPSEEK
                && !ModelProvider.DEEPSEEK.endpoint.equals(runtime.settings().endpoint());
        int count = separate ? 4 : 3;
        int part = (w + 4) / count;
        button(search ? tr("保存搜索 Key", "Save key") : tr("用于 /ai", "Use for /ai"),
                x, y + 157, part - 4, () -> save(true));
        if (separate) {
            button(tr("仅保存 /ds", "/ds only"), x + part, y + 157, part - 4, () -> save(false))
                    .setTooltip(Tooltip.create(Component.literal(tr("保留 /ai 当前选择，只更新 DeepSeek。",
                            "Update DeepSeek without changing /ai."))));
        }
        delete = button(tr("删除 Key", "Delete key"), x + part * (count - 2), y + 157, part - 4, this::deleteKey);
        button(tr("关闭", "Close"), x + part * (count - 1), y + 157, w - part * (count - 1), this::onClose);
        updateBinding();
    }

    private void cycleEffort() {
        var choices = Thinking.choices(address.strip(), model.strip());
        if (choices.isEmpty()) return;
        effort = choices.get((choices.indexOf(effort) + 1) % choices.size());
        clearStatus();
        updateEffort();
    }

    private void updateEffort() {
        var choices = Thinking.choices(address.strip(), model.strip());
        if (!choices.contains(effort)) effort = "";
        boolean available = !choices.isEmpty();
        effortButton.visible = effortButton.active = available;
        modelField.setWidth(available ? w - 98 : w);
        String label = switch (effort) {
            case "" -> tr("接口默认", "Default");
            case "off" -> tr("关闭", "Off");
            case "on" -> tr("开启", "On");
            default -> effort;
        };
        effortButton.setMessage(Component.literal(tr("思考 · ", "Think · ") + label));
        effortButton.setTooltip(Tooltip.create(Component.literal(tr("点击切换，保存后生效。默认不指定档位，思考可能增加用量。",
                "Click to cycle, then save. Default omits the parameter. Thinking can use more tokens."))));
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

    private void save(boolean activate) {
        clearStatus();
        AssistantRuntime.SaveResult result = search ? runtime.saveSearchKey(key.getValue())
                : runtime.saveSettings(address, model, key.getValue(), effort, activate);
        if (result.ok()) {
            key.setValue("");
            if (!search) select(ModelProvider.of(address));
        }
        if (result.ok() && !search && runtime.notice().isEmpty()) {
            status = activate ? tr("已保存。/ai 使用所选服务，/ds 固定使用 DeepSeek。",
                    "Saved. /ai uses your selection. /ds stays on DeepSeek.")
                    : tr("已更新 /ds，/ai 保持原选择。", "Updated /ds. Your /ai selection is unchanged.");
        } else {
            status = result.message();
        }
        updateBinding();
    }

    private void deleteKey() {
        if (!confirming) {
            confirming = true;
            delete.setMessage(Component.literal(tr("确认删除", "Confirm")));
            status = tr("再次点击将删除此页对应的 Key。", "Click again to delete the key for this endpoint.");
            return;
        }
        AssistantRuntime.SaveResult result = search ? runtime.deleteSearchKey() : runtime.deleteKey(address);
        aiLabel = "/ai  ·  " + runtime.configuredId("ai");
        dsLabel = "/ds  ·  " + runtime.configuredId("ds");
        key.setValue("");
        clearStatus();
        status = english() ? (result.ok() ? "Key deleted." : "Could not confirm deletion.") : result.message();
        updateBinding();
    }

    private void label(GuiGraphics g, String text, int offset, int color) {
        g.drawString(font, fit(text, w), x, y + offset, color);
    }

    private String fit(String text, int width) {
        return font.width(text) <= width ? text : font.plainSubstrByWidth(text, width - font.width("…")) + "…";
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fillGradient(0, 0, width, height, 0x7710181c, 0xb008111a);
        g.fillGradient(x - 10, y - 8, x + w + 10, y + 220, 0xff1b3035, GuidePanel.INK);
        g.renderOutline(x - 10, y - 8, w + 20, 228, 0xff668480);
        g.fill(x - 9, y - 7, x + w + 9, y - 5, GuidePanel.MINT);
        g.fill(x - 9, y - 7, x + 36, y - 5, GuidePanel.GOLD);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        if (choosing) {
            label(g, tr("选择模型服务商 · 保存后生效", "Choose a provider · Save to activate"), 0, 0x89DDFF);
            return;
        }
        int half = (w - 6) / 2;
        g.drawString(font, fit(aiLabel, half), x, y + 1, GuidePanel.MINT);
        g.drawString(font, fit(dsLabel, half), x + half + 6, y + 1, GuidePanel.MINT);
        if (mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 12)
            setTooltipForNextRenderPass(Component.literal(aiLabel + "\n" + dsLabel));
        if (search) {
            label(g, tr("可选服务 · DeepSeek Search", "Optional · DeepSeek Search"), 54, 0xFFFFFF);
            label(g, tr("开启联网搜索后，下一次提问会发送给 DeepSeek。", "Web search sends your next question to DeepSeek."), 66, 0xDDDDDD);
            label(g, tr("搜索结果由提问命令对应的模型总结。", "The model for that command can summarize the results."), 81, 0xDDDDDD);
            label(g, tr("密钥分开保存，搜索与总结可能分别计费。", "Separate keys. Both services may charge you."), 96, 0xDDDDDD);
        } else {
            String hint = switch (provider) {
                case CUSTOM -> tr("完整 HTTPS 地址 · Chat Completions 兼容接口", "Full HTTPS URL for Chat Completions");
                case DOUBAO -> tr("北京 · 选择预设或填写方舟接入点 ID（ep-…）", "Beijing · Select a model or enter an ep-… ID");
                case QWEN -> tr("百炼北京 · 可编辑", "Bailian Beijing");
                case KIMI -> tr("月之暗面（中国） · 选择预设或编辑下方 ID", "Moonshot China · Select or type a model ID");
                default -> java.net.URI.create(provider.endpoint).getHost()
                        + tr(" · 可编辑模型 ID", " · Editable model ID");
            };
            String response = tr("接口回传的 model  ·  ", "API model  ·  ")
                    + runtime.reportedModel(address, model, effort);
            label(g, response, 14, GuidePanel.GOLD);
            if (mouseX >= x && mouseX < x + w && mouseY >= y + 13 && mouseY < y + 26)
                setTooltipForNextRenderPass(Component.literal(response));
            label(g, tr("配置的模型 ID  ·  ", "Configured ID  ·  ") + hint, 77, GuidePanel.MUTED);
        }
        label(g, search ? tr("搜索 API Key", "Search API key") : provider.displayName(english()) + " API Key", 117, 0xDDDDDD);
        String info = !status.isEmpty() ? status : !runtime.notice().isEmpty() ? runtime.notice()
                : search ? tr("只想查配方？使用 /ai local 配方 工作台，无需密钥。", "For offline recipes, try /ai local recipe crafting table.")
                : provider == ModelProvider.CUSTOM ? tr("仅填写可信地址。问题和密钥会发送到该地址。", "Only use a trusted URL. It receives your questions and key.")
                : tr("切页不会切换模型。保存后生效，服务商可能收取费用。", "Save to activate. Your provider may charge for API calls.");
        int row = 183;
        if (!search && Thinking.retiring(address.strip(), model.strip())) {
            label(g, tr("旧别名计划于 2027-03-01 下线，请手动选新 ID。", "Old alias retires 2027-03-01. Select a new ID."), row, 0xffff9784);
            row += 12;
        }
        for (var line : font.split(Component.literal(info), w)) {
            if (row + font.lineHeight > 218 || y + row + font.lineHeight > height) break;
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
            if (key != null) key.setValue("");
            minecraft.setScreen(minecraft.level == null ? null : parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

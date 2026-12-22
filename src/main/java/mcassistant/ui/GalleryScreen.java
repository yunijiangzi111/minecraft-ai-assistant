package mcassistant.ui;

import static mcassistant.ui.UiText.tr;

import com.mojang.blaze3d.platform.NativeImage;
import mcassistant.core.local.GalleryFiles;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** One local preview at a time. All decoding is off-thread and stale completions release their image. */
final class GalleryScreen extends GuidePanel {
    private final Screen parent;
    private final Path instance;
    private List<Path> files = List.of();
    private int index, generation, imageWidth, imageHeight;
    private ResourceLocation texture;
    private boolean started, loading;
    private String note = "";

    GalleryScreen(Screen parent, Path instance) {
        super(Component.literal(tr("截图图库", "Gallery")));
        this.parent = parent;
        this.instance = instance;
    }

    @Override protected void init() {
        super.init();
        control(12, 10, "<", tr("返回", "Back"), this::onClose);
        control(277, 10, "×", tr("关闭", "Close"), () -> minecraft.setScreen(null));
        control(12, 190, "<", tr("上一张", "Previous"), () -> show(index - 1)).active = !loading && index > 0;
        control(277, 190, ">", tr("下一张", "Next"), () -> show(index + 1)).active = !loading && index + 1 < files.size();
        if (started) return;
        started = true;
        note = tr("查找本实例截图…", "Looking for screenshots…");
        int token = ++generation;
        CompletableFuture.supplyAsync(() -> {
            try { return GalleryFiles.recent(instance); }
            catch (IOException | RuntimeException ex) { return null; }
        }).thenAcceptAsync(result -> {
            if (generation != token || minecraft.screen != this) return;
            if (result == null) note = tr("截图目录不可读", "Screenshot folder unavailable");
            else if (result.isEmpty()) note = tr("还没有截图，可在游戏中按 F2 保存。", "No screenshots yet. Use F2 in game.");
            else { files = result; show(0); }
        }, minecraft);
    }

    private void show(int pos) {
        if (loading || pos < 0 || pos >= files.size()) return;
        release();
        index = pos;
        loading = true;
        note = tr("读取中…", "Loading…");
        int token = ++generation;
        Path file = files.get(pos);
        rebuildWidgets();
        CompletableFuture.supplyAsync(() -> {
            try { return NativeImage.read(GalleryFiles.read(instance, file)); }
            catch (IOException | RuntimeException ex) { return null; }
        }).thenAcceptAsync(image -> {
            if (token != generation || minecraft.screen != this) {
                if (image != null) image.close();
                return;
            }
            loading = false;
            note = tr("这张截图不可读，或尺寸超过限制。", "Unreadable or oversized screenshot.");
            if (image != null) {
                DynamicTexture uploaded = null;
                try {
                    imageWidth = image.getWidth();
                    imageHeight = image.getHeight();
                    uploaded = new DynamicTexture(image);
                    texture = minecraft.getTextureManager().register("mcassistant_gallery", uploaded);
                } catch (RuntimeException failure) {
                    if (uploaded != null) uploaded.close();
                    else image.close();
                }
            }
            rebuildWidgets();
        }, minecraft);
    }

    private void release() {
        if (texture != null) {
            minecraft.getTextureManager().release(texture);
            texture = null;
        }
    }

    @Override public void removed() { generation++; release(); super.removed(); }
    @Override public void onClose() { minecraft.setScreen(minecraft.level == null ? null : parent); }
    @Override public boolean mouseScrolled(double x, double y, double h, double v) {
        if (v == 0) return false;
        show(index + (v > 0 ? -1 : 1));
        return true;
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        super.renderBackground(g, mx, my, delta);
        text(g, title.getString(), 39, 15, MINT);
        String count = files.isEmpty() ? "" : (index + 1) + " / " + files.size();
        text(g, count, 267 - font.width(count), 15, GOLD);
        rect(g, 12, 34, 284, 150, 0xff0b1519);
        if (texture == null) centered(g, note, W / 2, 104, MUTED);
        else {
            float ratio = Math.min(284f / imageWidth, 150f / imageHeight);
            int w = Math.max(1, Math.round(imageWidth * ratio)), h = Math.max(1, Math.round(imageHeight * ratio));
            g.blit(texture, left + (W - w) / 2, top + 34 + (150 - h) / 2, w, h, 0f, 0f,
                    imageWidth, imageHeight, imageWidth, imageHeight);
        }
        if (!files.isEmpty()) centered(g, fit(files.get(index).getFileName().toString(), 234), W / 2, 195, PAPER);
    }
}

package mcassistant.probe;

import mcassistant.core.local.GalleryFiles;
import mcassistant.core.local.PrivateRequest;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.local.ShortcutCheck;
import mcassistant.core.local.TerminalSession;
import mcassistant.core.local.ShortcutCheck.Binding;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.List;

final class TerminalTests {
    static void run(Checks c) throws Exception {
        c.equal("/ai ", ShortcutCheck.DRAFT, "Include the space after the command");
        String r = "key.keyboard.r", period = "key.keyboard.period";
        var keys = List.of(new Binding("ai", r), new Binding("jei", r), new Binding("spells", r),
                new Binding("swap", r), new Binding("swap", r), new Binding("terminal", "key.keyboard.comma"));
        var conflict = ShortcutCheck.inspect("ai", r, keys);
        c.equal(List.of("jei", "spells", "swap"), conflict.conflicts(), "Unique actions in registration order");
        c.equal(period, conflict.suggestion(), "First free single key");
        c.isTrue(!ShortcutCheck.inspect("ai", period, keys).blocked(), "Free key");
        c.isTrue(!ShortcutCheck.inspect("terminal", "key.keyboard.comma", keys).blocked(), "Ignore its own mapping");
        c.isTrue(!ShortcutCheck.inspect("ai", "key.keyboard.unknown", keys).blocked(), "Unbound");
        for (var question : List.of("你能看到我背包里的东西吗？背饰的下界合金背包，不是物品栏背包",
                "饰品背包", "检查背饰背包", "我背包里有什么", "背包", "下界合金背包", "Can you see my equipped backpack?",
                "backpack contents", "Check my Curios backpack")) {
            c.equal(PrivateRequest.PACK, PrivateRequest.parse(question), question);
        }
        for (var question : List.of("我背包里能做多少个主手？", "能做多少 火把", "配方 下界合金背包", "recipe backpack",
                "背包怎么合成", "missing 2 minecraft:stick", "What is a backpack?", "铁锭")) {
            c.equal(PrivateRequest.NONE, PrivateRequest.parse(question), "Do not hijack a lookup: " + question);
        }
        c.equal(RecipeQuery.Kind.USES, RecipeQuery.parse("查用途铁锭").kind(), "Direct uses");
        for (String input : List.of("请问，铁锭能做成什么？", "铁锭可以用来做什么", "铁锭有什么用", "铁锭能合成什么？"))
            c.equal(new RecipeQuery(RecipeQuery.Kind.USES, "铁锭", 1, 1), RecipeQuery.parse(input), input);
        for (String input : List.of("uses for Iron Ingot", "What is the Iron Ingot used for?",
                "what can I craft with Iron Ingot?", "tell me what can I make with Iron Ingot?"))
            c.equal(new RecipeQuery(RecipeQuery.Kind.USES, "Iron Ingot", 1, 1), RecipeQuery.parse(input), input);
        for (String input : List.of("我手上的物品有什么用途", "这个能做什么", "What is this used for?", "uses for my held item"))
            c.isTrue(RecipeQuery.parse(input).held(), input);
        for (String input : List.of("你能做什么", "这个模组有什么用", "What can I craft with my backpack?",
                "铁锭;缺料 1 木板能做什么", "我有多少铁锭能做什么", "顺便问，铁锭能合成什么", "铁锭\n红石有什么用"))
            c.equal(null, RecipeQuery.parse(input), input);
        c.equal("铁锭", RecipeQuery.parse("查用途 铁锭 @create #2").target(), "Uses filters");
        c.equal(PrivateRequest.HOME, PrivateRequest.parse("终端"), "Home");
        c.equal(PrivateRequest.PLANS, PrivateRequest.parse("plans"), "Plans");
        c.equal(PrivateRequest.PALETTE, PrivateRequest.parse("建筑搭配"), "Block suggestions");
        var session = new TerminalSession();
        var other = new TerminalSession();
        var plan = new RecipeQuery(RecipeQuery.Kind.SUPPLY, "create:precision_mechanism", 11, 2);
        session.remember(plan, 99);
        session.remember(plan, 99);
        c.equal(1, session.plans().size(), "Duplicate avoided");
        c.equal(99, session.plans().getFirst().confidence(), "Store actual confidence");
        session.remember(new RecipeQuery(RecipeQuery.Kind.USES, "minecraft:torch", 1, 1), 95);
        session.remember(new RecipeQuery(RecipeQuery.Kind.PLAN, "unregistered", 1, 1), 95);
        c.equal(1, session.plans().size(), "Only replayable plans");
        session.record("a question", "an answer");
        session.record("推荐一套配色方案", "calcite");
        session.record("sk-syntheticFixture123456", "ignored");
        c.equal(2, session.history().size(), "Keep only safe replies");
        c.isTrue(session.history().getFirst().recommendation(), "Suggestions view");
        session.mark(new TerminalSession.Point("overworld", 123, 64, 32));
        c.isTrue(other.points().isEmpty() && other.history().isEmpty() && other.plans().isEmpty(), "Session isolation");
        session.clear();
        c.isTrue(session.points().isEmpty() && session.history().isEmpty() && session.plans().isEmpty(), "Clear on disconnect");
        var root = Files.createTempDirectory("assistant-gallery");
        try {
            c.isTrue(GalleryFiles.recent(root).isEmpty(), "Missing folder");
            var folder = Files.createDirectory(root.resolve("screenshots"));
            var png = folder.resolve("screenshot.png");
            var bad = folder.resolve("other.txt");
            var outside = root.resolve("outside.png");
            byte[] header = ByteBuffer.allocate(33).putLong(0x89504e470d0a1a0aL).putInt(13).putInt(0x49484452)
                    .putInt(1920).putInt(1080).array();
            for (var file : List.of(png, bad, outside)) Files.write(file, header);
            c.equal(List.of(png), GalleryFiles.recent(root), "Only instance PNG files");
            c.equal(33, GalleryFiles.read(root, png).length, "Safe bounds before native image decoding");
            for (var path : List.of(bad, outside)) {
                try { GalleryFiles.read(root, path); c.isTrue(false, "Non-screenshot should fail"); }
                catch (IOException expected) { c.isTrue(true, "Block non-gallery path"); }
            }
            ByteBuffer.wrap(header).putInt(16, 65536);
            Files.write(png, header);
            try { GalleryFiles.read(root, png); c.isTrue(false, "Oversized image"); }
            catch (IOException expected) { c.isTrue(true, "Reject large dimensions"); }
        } finally {
            for (String path : List.of("screenshots/screenshot.png", "screenshots/other.txt", "outside.png", "screenshots"))
                Files.deleteIfExists(root.resolve(path));
            Files.deleteIfExists(root);
        }
    }
}

package mcassistant.probe;

import static mcassistant.core.Messages.tr;

import mcassistant.core.ChatText;
import mcassistant.core.local.ItemCatalog;
import mcassistant.core.local.LocalAnswer;
import mcassistant.core.local.LocalAnswerProvider;
import mcassistant.core.local.LocalQuestion;
import mcassistant.core.local.RecipeQuery;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * 本地数据：主手物品，以及主手或指定物品的运行时配方。
 *
 * <p>仅按需核对主背包、快捷栏和当前玩家的已同步饰品背包。主手信息实时读取。不采集坐标、私聊或存档路径。
 * 配方按产物建立索引，配方同步或离开世界后作废。
 */
public final class LocalKnowledge implements LocalAnswerProvider {

    private static final int MAX_RECIPES = 5;
    private static final int MAX_NAME_MATCHES = 5;
    private static final Pattern ITEM_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern RECIPE_TOPIC = Pattern.compile("配方|合成|制作|材料|怎么做|加工|生产|量产|自动化|获得|获取|原料|做法|recipe|craft|ingredients?|manufactur|automat|how to make");

    private final RecipeIndex<Item, RecipeMatch> recipes =
            new RecipeIndex<>(Comparator.comparing(match -> match.holder().id().toString()));
    private final RecipeGuide guide = new RecipeGuide();
    private ItemCatalog catalog;
    private Language indexedLanguage;
    private Map<String, List<ResourceLocation>> itemNames = Map.of();

    @Override
    public LocalAnswer answer(String question) {
        LocalQuestion.Request request = LocalQuestion.parse(question);
        LocalQuestion intent = request.kind();
        if (intent == LocalQuestion.NONE) {
            return null;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return LocalAnswer.unavailable(tr("还没有进入世界，本地数据暂时不可用", "Join a world to use local data."));
        }
        ClientPacketListener connection = minecraft.getConnection();
        if (intent == LocalQuestion.NAMED_RECIPE) {
            return resolveItem(request.target(), question, item ->
                    describeRecipes(minecraft, item, connection, tr("查询物品：", "Item: ") + displayName(item)));
        }
        ItemStack held = minecraft.player.getMainHandItem();
        if (held.isEmpty()) {
            return LocalAnswer.unavailable(tr("主手没有物品，先拿一件物品再问", "Your main hand is empty. Hold an item first."));
        }
        return intent == LocalQuestion.HELD_ITEM
                ? describeHeld(held)
                : describeRecipes(minecraft, held.getItem(), connection,
                        tr("主手物品：", "Main hand: ") + held.getHoverName().getString());
    }

    @Override
    public LocalAnswer answerPrivate(String question) { return resolvePrivate(question, false); }

    @Override
    public LocalAnswer prepareView(String question) { return resolvePrivate(question, true); }

    private LocalAnswer resolvePrivate(String question, boolean graphical) {
        RecipeQuery parsed = RecipeQuery.parse(question);
        if (parsed == null) {
            var request = LocalQuestion.parse(question);
            if (request.kind() == LocalQuestion.HELD_RECIPE)
                parsed = new RecipeQuery(RecipeQuery.Kind.RECIPE, "held", 1, 1);
            else if (request.kind() == LocalQuestion.NAMED_RECIPE)
                parsed = new RecipeQuery(RecipeQuery.Kind.RECIPE, request.target(), 1, 1);
            else return answer(question);
        }
        var query = parsed;
        String error = query.error();
        if (error != null) return LocalAnswer.unavailable(error);
        Minecraft game = Minecraft.getInstance();
        ClientPacketListener connection = game.getConnection();
        if (game.player == null || game.level == null || connection == null) {
            return LocalAnswer.unavailable(tr("请先进入世界", "Join a world first."));
        }
        Function<Item, LocalAnswer> lookup = item -> {
            if (graphical && query.kind() != RecipeQuery.Kind.JEI && query.kind() != RecipeQuery.Kind.JEI_USES)
                return LocalAnswer.deferred(new RecipeQuery(query.kind(), itemId(item), query.amount(),
                        query.page(), query.namespace()));
            return lookup(item, query);
        };
        if (query.held()) {
            ItemStack held = game.player.getMainHandItem();
            if (held.isEmpty()) return LocalAnswer.unavailable(tr("主手没有物品", "Your main hand is empty."));
            return lookup.apply(held.getItem());
        }
        return resolveItem(query.target(), null, lookup);
    }

    LocalAnswer lookup(Item item, RecipeQuery query) {
        var game = Minecraft.getInstance();
        var connection = game.getConnection();
        if (connection == null || game.player == null || game.level == null)
            return LocalAnswer.unavailable(tr("请先进入世界", "Join a world first."));
        var resolved = new RecipeQuery(query.kind(), itemId(item), query.amount(), query.page(), query.namespace());
        if (query.kind() == RecipeQuery.Kind.JEI || query.kind() == RecipeQuery.Kind.JEI_USES)
            return RecipeViewer.fromChat(item, query.kind() == RecipeQuery.Kind.JEI_USES);
        LocalAnswer answer = switch (query.kind()) {
            case USES -> guide.uses(game, connection, item, resolved);
            case RECIPE -> describeRecipes(game, item, connection, displayName(item));
            default -> guide.plan(item, resolved, input -> recipesFor(game, connection, input));
        };
        return answer.withView(resolved);
    }

    mcassistant.ui.CraftingScreen.Plans crafts(Item item) {
        var game = Minecraft.getInstance();
        return RecipeGuide.plans(recipesFor(game, game.getConnection(), item));
    }

    public void invalidate() {
        recipes.clear();
        guide.clear();
    }

    private LocalAnswer resolveItem(String target, String question, Function<Item, LocalAnswer> lookup) {
        if (target.isEmpty()) {
            return LocalAnswer.unavailable(tr("请输入 /ai 配方 <物品名或 ID>，例如 /ai 配方 minecraft:diamond_sword", "Use /ai recipe <name or ID>, e.g. /ai recipe minecraft:diamond_sword"));
        }
        ResourceLocation id = ResourceLocation.tryParse(target.toLowerCase(Locale.ROOT));
        if (id == null || target.indexOf(':') < 0) {
            List<ResourceLocation> matchingNames = lookupNames(target);
            if (matchingNames.size() > 1) {
                int shown = Math.min(matchingNames.size(), MAX_NAME_MATCHES);
                List<String> candidates = matchingNames.stream().map(ResourceLocation::toString).sorted()
                        .limit(shown).toList();
                String remaining = shown < matchingNames.size() ? tr(" 等 ", " of ") + matchingNames.size() + tr(" 项", " matches") : "";
                return LocalAnswer.unavailable(tr("找到同名物品：", "Multiple matches: ") + String.join(tr("、", ", "), candidates) + remaining
                        + tr("。请把物品名换成完整 ID", ". Replace the name with a full item ID."));
            }
            if (!matchingNames.isEmpty()) {
                id = matchingNames.getFirst();
            } else if (id == null && target.matches("[a-zA-Z0-9_]+(?: [a-zA-Z0-9_]+)+")) {
                id = ResourceLocation.tryParse("minecraft:" + nameKey(target).replace(' ', '_'));
            }
        }
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
            // 「怎么做玫瑰石英自动化产线」描述的是设计问题。让模型结合物品及配方解释。
            if (question != null && !question.stripLeading().startsWith("配方") && target.indexOf(':') < 0
                    && (target.contains("自动") || target.contains("产线") || target.contains("批量")
                    || target.contains("高效") || target.contains("生产线")
                    || target.matches("(?i).*(?:automation|production line|automated|factory|farm|efficiently).*"))) {
                return null;
            }
            return LocalAnswer.unavailable(tr("没有找到物品「", "Item not found: ‘") + target + tr("」，请核对游戏里的完整名称或物品 ID", "’. Check the in-game name or use the item ID."));
        }
        return lookup.apply(BuiltInRegistries.ITEM.get(id));
    }

    static String displayName(Item item) {
        String name = ChatText.flatten(defaultName(item));
        return name.isBlank() || name.equals(item.getDescriptionId()) ? itemId(item) : name;
    }

    private void indexNames() {
        Language language = Language.getInstance();
        if (language != indexedLanguage) {
            Map<String, List<ResourceLocation>> names = new HashMap<>();
            List<ItemCatalog.Entry> entries = new ArrayList<>();
            for (Item item : BuiltInRegistries.ITEM) {
                String name = defaultName(item);
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
                if (id != null && item != Items.AIR) {
                    entries.add(new ItemCatalog.Entry(id.toString(), name.isBlank() ? id.toString() : ChatText.flatten(name)));
                }
                if (id != null && !name.isBlank() && !name.equals(item.getDescriptionId())) {
                    names.computeIfAbsent(nameKey(name), ignored -> new ArrayList<>()).add(id);
                }
            }
            itemNames = names;
            catalog = new ItemCatalog(entries);
            indexedLanguage = language;
        }
    }

    List<ItemCatalog.Entry> findItems(String term) {
        indexNames();
        return catalog.find(term);
    }

    mcassistant.ui.ProcessScreen.Plans processes(Item item) {
        var game = Minecraft.getInstance();
        var connection = game.getConnection();
        if (game.level == null || connection == null) return null;
        List<RecipeMatch> matches = recipesFor(game, connection, item);
        return MachineGuide.plans(item, matches);
    }

    private List<ResourceLocation> lookupNames(String target) {
        indexNames();
        return itemNames.getOrDefault(nameKey(target), List.of());
    }

    @Override
    public String modelContext(String question) {
        Minecraft game = Minecraft.getInstance();
        if (game.level == null || game.getConnection() == null) {
            return "";
        }
        indexNames();
        String text = nameKey(question);
        Set<ResourceLocation> targets = new LinkedHashSet<>();
        var ids = ITEM_ID.matcher(text);
        while (ids.find() && targets.size() < 2) {
            ResourceLocation id = ResourceLocation.tryParse(ids.group());
            if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
                targets.add(id);
            }
        }
        // 优先完整的长物品名，例如「玫瑰石英」中的「石英」不单独匹配。
        String remaining = ITEM_ID.matcher(text).replaceAll(" ");
        while (targets.size() < 2) {
            String rest = remaining;
            var name = itemNames.keySet().stream().filter(n -> n.length() >= 2 && mentions(rest, n))
                    .max(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder()));
            if (name.isEmpty()) {
                break;
            }
            List<ResourceLocation> matches = itemNames.get(name.get());
            if (matches.size() == 1) {
                targets.add(matches.getFirst());
            }
            remaining = remaining.replace(name.get(), " ");
        }
        List<String> facts = new ArrayList<>();
        ModList.get().getMods().stream()
                .filter(mod -> targets.stream().anyMatch(id -> id.getNamespace().equals(mod.getModId()))
                        || mentions(text, mod.getModId()) || mentions(text, nameKey(mod.getDisplayName())))
                .limit(5).forEach(mod -> facts.add(tr("已加载 ", "Loaded ") + mod.getModId() + " " + mod.getVersion()));
        for (ResourceLocation id : targets) {
            facts.add(tr("已注册物品 ", "Registered item ") + id);
            if (RECIPE_TOPIC.matcher(text).find()) {
                Item item = BuiltInRegistries.ITEM.get(id);
                List<RecipeMatch> matches = recipesFor(game, game.getConnection(), item);
                facts.add(tr("以 ", "Synced recipes for ") + id + tr(" 为产物的已同步配方数：", ": ") + matches.size());
                for (RecipeMatch match : matches.stream().limit(2).toList()) {
                    facts.add(match.holder().id() + " | " + recipeLine(match, true));
                }
            }
        }
        String summary = String.join("\n", facts);
        return summary.length() > 1800 ? summary.substring(0, 1800) + "…" : summary;
    }

    private static boolean mentions(String text, String name) {
        if (name.isEmpty()) {
            return false;
        }
        for (int start = text.indexOf(name); start >= 0; start = text.indexOf(name, start + 1)) {
            int end = start + name.length();
            if ((start == 0 || !asciiWord(name.charAt(0)) || !asciiWord(text.charAt(start - 1)))
                    && (end == text.length() || !asciiWord(name.charAt(name.length() - 1)) || !asciiWord(text.charAt(end)))) {
                return true;
            }
        }
        return false;
    }

    private static boolean asciiWord(char c) {
        return c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_';
    }

    private static String nameKey(String name) {
        return name.strip().toLowerCase(Locale.ROOT);
    }

    private static String defaultName(Item item) {
        try {
            return item.getDefaultInstance().getHoverName().getString();
        } catch (RuntimeException e) {
            // 部分模组物品的名称依赖额外状态，保留 ID 查询。
            return "";
        }
    }

    private static LocalAnswer describeHeld(ItemStack held) {
        List<String> lines = new ArrayList<>();
        lines.add(tr("主手物品：", "Main hand: ") + held.getHoverName().getString());
        StringBuilder count = new StringBuilder(tr("数量：", "Count: ")).append(held.getCount());
        if (held.isDamageableItem()) {
            count.append(tr("，耐久 ", ", durability ")).append(held.getMaxDamage() - held.getDamageValue())
                    .append("/").append(held.getMaxDamage());
        }
        lines.add(count.toString());
        lines.add(tr("配方：问「手上物品怎么合成」可按已同步配方查询", "Use /ai recipe held to check synced recipes."));
        return LocalAnswer.of(lines);
    }

    private LocalAnswer describeRecipes(Minecraft minecraft, Item target,
                                               ClientPacketListener connection, String subject) {
        if (connection == null) {
            return LocalAnswer.unavailable(tr("当前没有连接到服务器，配方数据不可用", "Not connected. Recipes unavailable."));
        }
        if (minecraft.level == null) {
            return LocalAnswer.unavailable(tr("还没有进入世界，配方数据不可用", "Join a world to check recipes."));
        }
        List<RecipeMatch> matches = recipesFor(minecraft, connection, target);
        List<String> lines = new ArrayList<>();
        lines.add(subject);
        if (matches.isEmpty()) {
            lines.add(tr("没有找到以它作为产物的已同步配方", "No synced recipe produces this item."));
            lines.add(tr("它可能由模组动态生成，或只能通过交易、掉落、结构获得（本地未收录）", "It may come from trades, loot, structures or a dynamic mod recipe."));
            return LocalAnswer.of(lines);
        }
        int shown = Math.min(matches.size(), MAX_RECIPES);
        lines.add(tr("找到 ", "Synced recipes: ") + matches.size() + tr(" 条已同步配方", ""));
        for (RecipeMatch match : matches.subList(0, shown)) {
            lines.add(recipeLine(match, false));
        }
        if (matches.size() > shown) {
            lines.add(tr("另有 ", "Also ") + (matches.size() - shown) + tr(" 条配方未显示", " more not shown"));
        }
        List<RecipeQuery.Link> links = new ArrayList<>();
        String id = itemId(target);
        if (matches.stream().anyMatch(RecipeGuide::standardCraft)) {
            links.add(new RecipeQuery.Link(tr("看图", "View"), new RecipeQuery(RecipeQuery.Kind.VIEW, id, 1, 1)));
        }
        if (MachineGuide.supported(matches)) links.add(MachineGuide.link(id, 1));
        links.add(new RecipeQuery.Link(tr("查用途", "Uses"), new RecipeQuery(RecipeQuery.Kind.USES, id, 1, 1)));
        if (RecipeViewer.available()) links.add(new RecipeQuery.Link("JEI", new RecipeQuery(RecipeQuery.Kind.JEI, id, 1, 1)));
        return new LocalAnswer(lines, null, links);
    }

    private List<RecipeMatch> recipesFor(Minecraft minecraft, ClientPacketListener connection, Item target) {
        var manager = connection.getRecipeManager();
        return recipes.lookup(connection, manager, target, add -> {
            var registries = minecraft.level.registryAccess();
            for (RecipeHolder<?> holder : manager.getRecipes()) {
                ItemStack result;
                try {
                    result = holder.value().getResultItem(registries);
                } catch (RuntimeException e) {
                    continue;
                }
                if (result != null && !result.isEmpty()) {
                    add.accept(result.getItem(), new RecipeMatch(holder, result));
                }
            }
        });
    }

    private static String recipeLine(RecipeMatch match, boolean idsOnly) {
        Recipe<?> recipe = match.holder().value();
        ItemStack result = match.result();
        ResourceLocation typeKey = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
        ResourceLocation serializer = BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer());
        String method = switch (String.valueOf(serializer)) {
            case "minecraft:crafting_shapeless" -> tr("无序合成", "Shapeless crafting");
            case "minecraft:crafting_shaped" -> tr("有序合成", "Shaped crafting");
            case "minecraft:smelting" -> tr("熔炉", "Smelting");
            case "minecraft:blasting" -> tr("高炉", "Blasting");
            case "minecraft:smoking" -> tr("烟熏炉", "Smoking");
            case "minecraft:stonecutting" -> tr("切石机", "Stonecutting");
            case "minecraft:campfire_cooking" -> tr("营火", "Campfire");
            case "minecraft:smithing_transform", "minecraft:smithing_trim" -> tr("锻造台", "Smithing");
            default -> {
                String machine = mcassistant.core.local.CreateProcess.machine(String.valueOf(serializer));
                yield !machine.isBlank() ? machine : typeKey == null ? tr("未知类型", "Unknown type")
                        : typeKey.getPath().replace('_', ' ');
            }
        };
        StringBuilder line = new StringBuilder();
        line.append(method)
                .append(tr("：产出 ", ": output "))
                .append(idsOnly ? itemId(result.getItem()) : result.getHoverName().getString())
                .append(" ×").append(result.getCount());
        List<String> ingredients = new ArrayList<>();
        Map<Ingredient, Integer> counts = new LinkedHashMap<>();
        try {
            for (Ingredient ingredient : recipe.getIngredients()) {
                if (!ingredient.isEmpty()) {
                    counts.merge(ingredient, 1, Integer::sum);
                }
            }
            counts.forEach((ingredient, count) -> ingredients.add(describeIngredient(ingredient, idsOnly)
                    + (count == 1 ? "" : " ×" + count)));
        } catch (RuntimeException e) {
            return line.append(tr("；客户端未能读取该配方的材料", "; ingredients could not be read")).toString();
        }
        if (ingredients.isEmpty()) {
            line.append(tr("；材料：该配方由模组提供，客户端没有可读的材料列表（缺口）", "; the mod did not provide a readable ingredient list"));
        } else {
            line.append(tr("；材料：", "; ingredients: ")).append(String.join(" + ", ingredients));
        }
        return line.toString();
    }

    static String describeIngredient(Ingredient ingredient, boolean idsOnly) {
        ItemStack[] items = ingredient.getItems();
        if (items.length == 0) {
            return tr("未知材料", "Unknown ingredient");
        }
        String first = idsOnly ? itemId(items[0].getItem()) : ChatText.flatten(items[0].getHoverName().getString());
        if (items.length == 1) {
            return first;
        }
        return first + tr(" 等 ", " (one of ") + items.length + tr(" 种可选", " options)");
    }

    static String itemId(Item item) {
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
        return key == null ? tr("未知物品", "Unknown item") : key.toString();
    }

    record RecipeMatch(RecipeHolder<?> holder, ItemStack result) {
    }
}

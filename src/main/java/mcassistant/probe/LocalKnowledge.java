package mcassistant.probe;

import mcassistant.core.ChatText;
import mcassistant.core.local.LocalAnswer;
import mcassistant.core.local.LocalAnswerProvider;
import mcassistant.core.local.LocalQuestion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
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
import java.util.regex.Pattern;

/**
 * 本地数据：主手物品，以及主手或指定物品的运行时配方。
 *
 * <p>只读玩家自己主手那一格，不碰背包、坐标、私聊或存档路径。主手信息每次实时读取。
 * 配方按产物建立索引，配方同步或离开世界后作废。
 */
public final class LocalKnowledge implements LocalAnswerProvider {

    private static final int MAX_RECIPES = 5;
    private static final int MAX_NAME_MATCHES = 5;
    private static final int MAX_INGREDIENT_ALTERNATIVES = 4;
    private static final Pattern ITEM_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern RECIPE_TOPIC = Pattern.compile("配方|合成|制作|材料|怎么做|加工|生产|量产|自动化|获得|获取|原料|做法");

    private final RecipeIndex<Item, RecipeMatch> recipes =
            new RecipeIndex<>(Comparator.comparing(match -> match.holder().id().toString()));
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
            return LocalAnswer.unavailable("还没有进入世界，本地数据暂时不可用");
        }
        ClientPacketListener connection = minecraft.getConnection();
        if (intent == LocalQuestion.NAMED_RECIPE) {
            return describeNamedRecipe(minecraft, connection, request.target(), question);
        }
        ItemStack held = minecraft.player.getMainHandItem();
        if (held.isEmpty()) {
            return LocalAnswer.unavailable("主手没有物品，先拿一件物品再问");
        }
        return intent == LocalQuestion.HELD_ITEM
                ? describeHeld(held)
                : describeRecipes(minecraft, held.getItem(), connection,
                        "主手物品：" + held.getHoverName().getString());
    }

    public void invalidate() {
        recipes.clear();
    }

    private LocalAnswer describeNamedRecipe(Minecraft minecraft, ClientPacketListener connection, String target,
                                            String question) {
        if (target.isEmpty()) {
            return LocalAnswer.unavailable("请输入 /ai 配方 <物品名或 ID>，例如 /ai 配方 minecraft:diamond_sword");
        }
        ResourceLocation id = ResourceLocation.tryParse(target.toLowerCase(Locale.ROOT));
        if (id == null || target.indexOf(':') < 0) {
            List<ResourceLocation> matchingNames = lookupNames(target);
            if (matchingNames.size() > 1) {
                int shown = Math.min(matchingNames.size(), MAX_NAME_MATCHES);
                List<String> candidates = matchingNames.stream().map(ResourceLocation::toString).sorted()
                        .limit(shown).toList();
                String remaining = shown < matchingNames.size() ? " 等 " + matchingNames.size() + " 项" : "";
                return LocalAnswer.unavailable("找到同名物品：" + String.join("、", candidates) + remaining
                        + "。请用 /ai 配方 <完整 ID> 指定");
            }
            if (!matchingNames.isEmpty()) {
                id = matchingNames.getFirst();
            }
        }
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
            // 「怎么做玫瑰石英自动化产线」描述的是设计问题。让模型结合物品及配方解释。
            if (!question.stripLeading().startsWith("配方") && target.indexOf(':') < 0
                    && (target.contains("自动") || target.contains("产线") || target.contains("批量")
                    || target.contains("高效") || target.contains("生产线"))) {
                return null;
            }
            return LocalAnswer.unavailable("没有找到物品「" + target + "」，请核对游戏里的完整名称或物品 ID");
        }
        Item item = BuiltInRegistries.ITEM.get(id);
        String name = defaultName(item);
        return describeRecipes(minecraft, item, connection, "查询物品：" + (name.isEmpty() ? id.toString() : name));
    }

    private void indexNames() {
        Language language = Language.getInstance();
        if (language != indexedLanguage) {
            Map<String, List<ResourceLocation>> names = new HashMap<>();
            for (Item item : BuiltInRegistries.ITEM) {
                String name = defaultName(item);
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
                if (id != null && !name.isBlank() && !name.equals(item.getDescriptionId())) {
                    names.computeIfAbsent(nameKey(name), ignored -> new ArrayList<>()).add(id);
                }
            }
            itemNames = names;
            indexedLanguage = language;
        }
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
                .limit(5).forEach(mod -> facts.add("已加载 " + mod.getModId() + " " + mod.getVersion()));
        for (ResourceLocation id : targets) {
            facts.add("已注册物品 " + id);
            if (RECIPE_TOPIC.matcher(text).find()) {
                Item item = BuiltInRegistries.ITEM.get(id);
                List<RecipeMatch> matches = recipesFor(game, game.getConnection(), item);
                facts.add("以 " + id + " 为产物的已同步配方数：" + matches.size());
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
        lines.add("主手物品：" + held.getHoverName().getString() + "（" + itemId(held.getItem()) + "）");
        StringBuilder count = new StringBuilder("数量：").append(held.getCount());
        if (held.isDamageableItem()) {
            count.append("，耐久 ").append(held.getMaxDamage() - held.getDamageValue())
                    .append("/").append(held.getMaxDamage());
        }
        lines.add(count.toString());
        lines.add("配方：问「手上物品怎么合成」可按已同步配方查询");
        return LocalAnswer.of(lines);
    }

    private LocalAnswer describeRecipes(Minecraft minecraft, Item target,
                                               ClientPacketListener connection, String subject) {
        if (connection == null) {
            return LocalAnswer.unavailable("当前没有连接到服务器，配方数据不可用");
        }
        if (minecraft.level == null) {
            return LocalAnswer.unavailable("还没有进入世界，配方数据不可用");
        }
        List<RecipeMatch> matches = recipesFor(minecraft, connection, target);
        List<String> lines = new ArrayList<>();
        lines.add(subject + "（" + itemId(target) + "）");
        if (matches.isEmpty()) {
            lines.add("没有找到以它作为产物的已同步配方");
            lines.add("它可能由模组动态生成，或只能通过交易、掉落、结构获得（本地未收录）");
            return LocalAnswer.of(lines);
        }
        int shown = Math.min(matches.size(), MAX_RECIPES);
        lines.add("找到 " + matches.size() + " 条已同步配方");
        for (RecipeMatch match : matches.subList(0, shown)) {
            lines.add(recipeLine(match, false));
        }
        if (matches.size() > shown) {
            lines.add("另有 " + (matches.size() - shown) + " 条配方未显示");
        }
        return LocalAnswer.of(lines);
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
            case "minecraft:crafting_shapeless" -> "无序合成";
            case "minecraft:crafting_shaped" -> "有序合成";
            default -> typeKey == null ? "未知类型" : typeKey.toString();
        };
        StringBuilder line = new StringBuilder();
        line.append(method)
                .append("：产出 ")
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
            return line.append("；客户端未能读取该配方的材料").toString();
        }
        if (ingredients.isEmpty()) {
            line.append("；材料：该配方由模组提供，客户端没有可读的材料列表（缺口）");
        } else {
            line.append("；材料：").append(String.join(" + ", ingredients));
        }
        return line.toString();
    }

    private static String describeIngredient(Ingredient ingredient, boolean idsOnly) {
        ItemStack[] items = ingredient.getItems();
        if (items.length == 0) {
            return "未知材料";
        }
        String first = idsOnly ? itemId(items[0].getItem()) : ChatText.flatten(items[0].getHoverName().getString());
        if (items.length == 1) {
            return first;
        }
        String tail = items.length <= MAX_INGREDIENT_ALTERNATIVES
                ? ""
                : "…";
        return first + " 等 " + items.length + " 种可选" + tail;
    }

    private static String itemId(Item item) {
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
        return key == null ? "未知物品" : key.toString();
    }

    private record RecipeMatch(RecipeHolder<?> holder, ItemStack result) {
    }
}

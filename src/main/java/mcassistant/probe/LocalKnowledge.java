package mcassistant.probe;

import mcassistant.core.ChatText;
import mcassistant.core.local.LocalAnswer;
import mcassistant.core.local.LocalAnswerProvider;
import mcassistant.core.local.LocalQuestion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 本地数据：主手物品与它作为产物的运行时配方。
 *
 * <p>只读玩家自己主手那一格，不碰背包、坐标、私聊或存档路径；查询结果按
 * 「连接 + 配方管理器 + 物品 + 数量 + 入口类型」缓存，切世界、断线、重连时由
 * 运行时统一作废。
 */
public final class LocalKnowledge implements LocalAnswerProvider {

    private static final int MAX_RECIPES = 5;
    private static final int MAX_INGREDIENT_ALTERNATIVES = 4;

    private CacheKey cacheKey;
    private LocalAnswer cache;

    @Override
    public LocalAnswer answer(String question) {
        LocalQuestion intent = LocalQuestion.detect(question);
        if (intent == LocalQuestion.NONE) {
            return null;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return LocalAnswer.unavailable("还没有进入世界，本地数据暂时不可用");
        }
        ItemStack held = minecraft.player.getMainHandItem();
        if (held.isEmpty()) {
            return LocalAnswer.unavailable("主手没有物品，先拿一件物品再问");
        }
        ClientPacketListener connection = minecraft.getConnection();
        Object recipes = connection == null ? null : connection.getRecipeManager();
        CacheKey key = new CacheKey(connection, recipes, held.getItem(), held.getCount(), intent);
        if (key.equals(cacheKey) && cache != null) {
            return cache;
        }
        LocalAnswer answer = intent == LocalQuestion.HELD_ITEM
                ? describeHeld(held)
                : describeRecipes(minecraft, held, connection);
        cacheKey = key;
        cache = answer;
        return answer;
    }

    /** 切世界、断线、重连或手动重置时调用。 */
    public void invalidate() {
        cacheKey = null;
        cache = null;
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

    private static LocalAnswer describeRecipes(Minecraft minecraft, ItemStack held,
                                               ClientPacketListener connection) {
        if (connection == null) {
            return LocalAnswer.unavailable("当前没有连接到服务器，配方数据不可用");
        }
        if (minecraft.level == null) {
            return LocalAnswer.unavailable("还没有进入世界，配方数据不可用");
        }
        Item target = held.getItem();
        List<RecipeHolder<?>> matches = new ArrayList<>();
        for (RecipeHolder<?> holder : connection.getRecipeManager().getRecipes()) {
            Recipe<?> recipe = holder.value();
            ItemStack result;
            try {
                result = recipe.getResultItem(minecraft.level.registryAccess());
            } catch (RuntimeException e) {
                continue;
            }
            if (!result.isEmpty() && result.getItem() == target) {
                matches.add(holder);
            }
        }
        // 固定排序：同一批配方每次输出同一顺序，便于对照与截图核对
        matches.sort(Comparator.comparing(holder -> holder.id().toString()));

        List<String> lines = new ArrayList<>();
        lines.add("主手物品：" + held.getHoverName().getString() + "（" + itemId(target) + "）");
        if (matches.isEmpty()) {
            lines.add("没有找到以它作为产物的已同步配方");
            lines.add("它可能由模组动态生成，或只能通过交易、掉落、结构获得（本地未收录）");
            return LocalAnswer.of(lines);
        }
        lines.add("找到 " + matches.size() + " 条配方，按配方 ID 排序显示前 "
                + Math.min(matches.size(), MAX_RECIPES) + " 条");
        int shown = Math.min(matches.size(), MAX_RECIPES);
        for (int i = 0; i < shown; i++) {
            RecipeHolder<?> holder = matches.get(i);
            Recipe<?> recipe = holder.value();
            ItemStack result = recipe.getResultItem(minecraft.level.registryAccess());
            ResourceLocation typeKey = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
            StringBuilder line = new StringBuilder();
            line.append("配方 ").append(typeKey == null ? "未知类型" : typeKey.toString())
                    .append("：产出 ")
                    .append(result.getHoverName().getString())
                    .append(" ×").append(result.getCount());
            List<String> ingredients = new ArrayList<>();
            for (Ingredient ingredient : recipe.getIngredients()) {
                if (ingredient.isEmpty()) {
                    continue;
                }
                ingredients.add(describeIngredient(ingredient));
            }
            if (ingredients.isEmpty()) {
                line.append("；材料：该配方由模组提供，客户端没有可读的材料列表（缺口）");
            } else {
                line.append("；材料：").append(String.join(" + ", ingredients));
            }
            lines.add(line.toString());
        }
        if (matches.size() > shown) {
            lines.add("另有 " + (matches.size() - shown) + " 条配方未显示");
        }
        return LocalAnswer.of(lines);
    }

    private static String describeIngredient(Ingredient ingredient) {
        ItemStack[] items = ingredient.getItems();
        if (items.length == 0) {
            return "未知材料";
        }
        String first = ChatText.flatten(items[0].getHoverName().getString());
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

    private record CacheKey(Object connection, Object recipes, Item item, int count, LocalQuestion intent) {
        @Override
        public boolean equals(Object other) {
            if (!(other instanceof CacheKey key)) {
                return false;
            }
            return connection == key.connection
                    && recipes == key.recipes
                    && item == key.item
                    && count == key.count
                    && intent == key.intent;
        }

        @Override
        public int hashCode() {
            return Objects.hash(System.identityHashCode(connection), System.identityHashCode(recipes),
                    item, count, intent);
        }
    }
}

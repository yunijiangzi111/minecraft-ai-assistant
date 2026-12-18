package mcassistant.probe;

import mcassistant.core.local.CraftPlan;
import mcassistant.core.local.StockPlan;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

/** Explicit local lookups only. Do not include armor, off-hand, containers or nested storage. */
public final class InventoryCheck {
    private InventoryCheck() {}

    public static StockPlan read(CraftPlan<Ingredient> plan) {
        var player = Minecraft.getInstance().player;
        if (player == null) throw new IllegalStateException("Not in a world");
        return StockPlan.calculate(plan, player.getInventory().items, ItemStack::getCount, Ingredient::test);
    }
}

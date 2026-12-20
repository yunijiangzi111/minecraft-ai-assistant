package mcassistant.probe;

import mcassistant.core.local.CraftPlan;
import mcassistant.core.local.CapacityReport;
import mcassistant.core.local.CreateProcess;
import mcassistant.core.local.StockPlan;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.List;
import java.util.function.IntFunction;

/** Explicit local lookups only. Do not include armor, off-hand, containers or nested storage. */
public final class InventoryCheck {
    private InventoryCheck() {}

    static CapacityReport capacity(String machine, CreateProcess.Yield output, CraftPlan<Ingredient> oneRun,
                                   IntFunction<List<String>> separate) {
        var player = Minecraft.getInstance().player;
        if (player == null) throw new IllegalStateException("Not in a world");
        var stock = StockPlan.capacity(oneRun, player.getInventory().items, ItemStack::getCount, Ingredient::test);
        return CapacityReport.create(machine, output, oneRun, stock,
                ingredient -> LocalKnowledge.describeIngredient(ingredient, false), separate);
    }

    public static StockPlan read(CraftPlan<Ingredient> plan) {
        var player = Minecraft.getInstance().player;
        if (player == null) throw new IllegalStateException("Not in a world");
        return StockPlan.calculate(plan, player.getInventory().items, ItemStack::getCount, Ingredient::test);
    }
}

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

/** Private and explicit. The same material snapshot can be shared by all options of one comparison. */
public final class InventoryCheck {
    private InventoryCheck() {}

    public record Snapshot(List<ItemStack> stacks, String scope) {
        public StockPlan read(CraftPlan<Ingredient> plan) {
            return StockPlan.calculate(plan, stacks, ItemStack::getCount, Ingredient::test);
        }
    }

    public static Snapshot capture() {
        var player = Minecraft.getInstance().player;
        if (player == null) throw new IllegalStateException("Not in a world");
        var packs = EquippedPacks.read();
        if (player != Minecraft.getInstance().player) throw new IllegalStateException("Player changed");
        var stacks = new java.util.ArrayList<ItemStack>();
        for (var stack : player.getInventory().items) if (!stack.isEmpty()) stacks.add(stack.copy());
        for (var pack : packs.packs()) if (pack.readable()) stacks.addAll(pack.items());
        return new Snapshot(List.copyOf(stacks), packs.scope());
    }

    static CapacityReport capacity(String machine, CreateProcess.Yield output, CraftPlan<Ingredient> oneRun,
                                   IntFunction<List<String>> separate) {
        var snapshot = capture();
        var stock = StockPlan.capacity(oneRun, snapshot.stacks(), ItemStack::getCount, Ingredient::test);
        var report = CapacityReport.create(machine, output, oneRun, stock,
                ingredient -> LocalKnowledge.describeIngredient(ingredient, false), separate);
        var lines = new java.util.ArrayList<>(report.lines());
        lines.add(1, snapshot.scope());
        return new CapacityReport(List.copyOf(lines), report.covered(), report.nextTarget());
    }
}

package mcassistant.probe;

import static mcassistant.core.Messages.tr;

import com.mojang.serialization.Codec;
import mcassistant.core.ChatText;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One client-thread read of the local player's functional Curios slots. No polling, packets or save access. */
public final class EquippedPacks {
    private static final int MAX_SLOTS = 256;
    private static final String CURIO_API = "top.theillusivec4.curios.api.";
    private static final String SOPH = "net.p3pp3rf1y.sophisticated";
    private EquippedPacks() {}

    public record Pack(String name, List<ItemStack> items, boolean syncedCopy, boolean readable) {
        public Pack { items = List.copyOf(items); }
    }

    public record Report(List<Pack> packs, String problem) {
        public Report { packs = List.copyOf(packs); }

        public String scope() {
            String main = tr("主背包和快捷栏", "Inventory + hotbar");
            if (!problem.isBlank()) return main + " · " + problem;
            if (packs.isEmpty()) return main + tr(" · 未检测到饰品背包", " · No equipped pack detected");
            long read = packs.stream().filter(Pack::readable).count();
            String included = read > 0 ? tr(" + 饰品背包 ×", " + packs ×") + read : "";
            String partial = read < packs.size() ? tr(" · 未读到的背包未计入", " · Unreadable packs excluded") : "";
            String synced = packs.stream().anyMatch(Pack::syncedCopy) ? tr("（同步快照）", " (synced copy)") : "";
            return main + included + synced + partial;
        }
    }

    public static Report read() {
        Minecraft game = Minecraft.getInstance();
        LocalPlayer player = game.player;
        if (player == null || game.level == null || !game.isSameThread())
            return failed(tr("当前无法读取玩家", "Local player unavailable"));
        if (!ModList.get().isLoaded("curios")) return failed(tr("无 Curios，未计饰品背包", "Curios absent, packs excluded"));
        List<Pack> result = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        int remaining = MAX_SLOTS;
        try {
            Object value = Class.forName(CURIO_API + "CuriosApi").getMethod("getCuriosInventory", LivingEntity.class)
                    .invoke(null, player);
            if (!(value instanceof java.util.Optional<?> opt) || opt.isEmpty())
                return failed(tr("饰品栏不可读，未计入", "Curios unreadable, excluded"));
            Object inventory = Class.forName(CURIO_API + "type.capability.ICuriosItemHandler")
                    .getMethod("getEquippedCurios").invoke(opt.get());
            if (!(inventory instanceof IItemHandler equipped) || equipped.getSlots() < 1 || equipped.getSlots() > 512)
                return failed(tr("饰品栏未同步，未计入", "Curios not synced, excluded"));
            for (int slot = 0; slot < equipped.getSlots(); slot++) {
                ItemStack pack = equipped.getStackInSlot(slot);
                if (pack.isEmpty()) continue;
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(pack.getItem());
                if (id == null || !(id.getPath().equals("backpack") || id.getPath().endsWith("_backpack")
                        || id.getNamespace().equals("sophisticatedbackpacks") && id.getPath().contains("backpack"))) continue;
                String name = LocalKnowledge.displayName(pack.getItem());
                try {
                    String custom = ChatText.flatten(pack.getHoverName().getString());
                    if (!custom.isBlank()) name = custom;
                    boolean sophisticated = id.getNamespace().equals("sophisticatedbackpacks");
                    var stacks = sophisticated ? syncedBackpack(game, pack, seen)
                            : container(pack, id.getNamespace().equals("fxntstorage"));
                    if (stacks.size() > remaining) throw new IllegalArgumentException("Inventory limit");
                    remaining -= stacks.size();
                    result.add(new Pack(name, stacks, sophisticated, true));
                } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
                    result.add(new Pack(name, List.of(), false, false));
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return failed(tr("无法读取饰品栏，未计入", "Cannot read Curios, excluded"));
        }
        if (game.player != player) return failed(tr("玩家已更换，请重新查询", "Player changed, try again"));
        return new Report(result, "");
    }

    private static Report failed(String detail) { return new Report(List.of(), detail); }

    private static List<ItemStack> container(ItemStack pack, boolean fxnt) throws ReflectiveOperationException {
        var contents = pack.get(DataComponents.CONTAINER);
        if (contents == null || contents.getSlots() > MAX_SLOTS) throw new IllegalStateException("Not synced");
        // Create: Storage also keeps ghost filters, upgrades and a crafting output in this component.
        // Read its own section indices instead of counting the whole component.
        boolean[] include = new boolean[contents.getSlots()];
        if (fxnt) {
            Class<?> layoutType = Class.forName("net.fxnt.fxntstorage.backpack.inventory.BackpackSlotLayout");
            Object layout = layoutType.getMethod("createLayout").invoke(null);
            for (String section : List.of("items", "tools")) {
                var part = layoutType.getMethod(section).invoke(layout);
                int start = (Integer) part.getClass().getMethod("getStartIndex").invoke(part);
                int size = (Integer) part.getClass().getMethod("getCount").invoke(part);
                if (start < 0 || size < 0 || start > MAX_SLOTS - size) throw new IllegalArgumentException("Unknown layout");
                for (int i = start; i < Math.min(start + size, include.length); i++) include[i] = true;
            }
        } else {
            java.util.Arrays.fill(include, true);
        }
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < include.length; i++) {
            if (!include[i]) continue;
            var stack = contents.getStackInSlot(i);
            if (!stack.isEmpty()) items.add(stack.copy());
        }
        // An absent/zero-length component can also be an unsynced default. Do not assert an empty bag.
        if (include.length == 0) throw new IllegalStateException("No slot data");
        return items;
    }

    /** Optional Sophisticated Backpacks 1.21.1. Read only an existing client snapshot for this equipped UUID.
     * The public getOrCreate method would fabricate an empty entry. Never call it or enumerate the cache. */
    private static List<ItemStack> syncedBackpack(Minecraft game, ItemStack pack, Set<UUID> seen)
            throws ReflectiveOperationException {
        DataComponentType<?> type = BuiltInRegistries.DATA_COMPONENT_TYPE.get(
                ResourceLocation.fromNamespaceAndPath("sophisticatedcore", "storage_uuid"));
        if (type == null || !(pack.get(type) instanceof UUID uuid) || !seen.add(uuid))
            throw new IllegalStateException("Missing or duplicate UUID");
        Class<?> storage = Class.forName(SOPH + "backpacks.backpack.BackpackStorage");
        var client = storage.getDeclaredField("clientStorageCopy");
        var contents = storage.getDeclaredField("backpackContents");
        if (!client.trySetAccessible() || !contents.trySetAccessible()
                || !(contents.get(client.get(null)) instanceof Map<?, ?> cache)
                || !(cache.get(uuid) instanceof CompoundTag data) || !data.contains("inventory", Tag.TAG_COMPOUND))
            throw new IllegalStateException("No client snapshot");
        CompoundTag inventory = data.getCompound("inventory");
        int size = inventory.getInt("Size");
        if (size <= 0 || size > MAX_SLOTS || !inventory.contains("Items", Tag.TAG_LIST))
            throw new IllegalStateException("Incomplete inventory");
        var entries = inventory.getList("Items", Tag.TAG_COMPOUND);
        if (entries.size() > size || inventory.get("Items") != entries)
            throw new IllegalStateException("Unknown list type");
        Object field = Class.forName(SOPH + "core.util.CodecHelper").getField("OVERSIZED_ITEM_STACK_CODEC").get(null);
        if (!(field instanceof Codec<?> codec)) throw new IllegalStateException("Unsupported codec");
        var ops = game.level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        Set<Integer> slots = new HashSet<>();
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.getCompound(i);
            int slot = entry.getInt("Slot");
            if (!entry.contains("Slot", Tag.TAG_INT) || slot < 0 || slot >= size || !slots.add(slot)
                    || !(codec.parse(ops, entry.copy()).result().orElseThrow() instanceof ItemStack stack)
                    || stack.isEmpty()) throw new IllegalStateException("Corrupt slot");
            items.add(stack);
        }
        return items;
    }
}

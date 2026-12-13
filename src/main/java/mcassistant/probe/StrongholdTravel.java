package mcassistant.probe;

import static mcassistant.core.Messages.tr;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** 房主确认后，在内置服务器查找实际生成的房间，再由玩家连接提交传送指令。 */
final class StrongholdTravel {
    private StrongholdTravel() {}

    static void start() {
        Minecraft game = Minecraft.getInstance();
        var server = game.getSingleplayerServer();
        var clientPlayer = game.player;
        var clientLevel = game.level;
        if (server == null || clientPlayer == null || clientLevel == null) return;
        var uuid = clientPlayer.getUUID();
        var dimension = clientLevel.dimension();
        clientPlayer.displayClientMessage(Component.literal(tr("[AI] 正在定位最近的要塞…", "[AI] Locating the nearest stronghold…")), false);
        server.execute(() -> {
            var player = server.getPlayerList().getPlayer(uuid);
            if (player == null || player.serverLevel().dimension() != dimension) return;
            BlockPos landing = null;
            String failure = tr("当前维度未找到可站立的要塞房间。", "No safe stronghold room found in this dimension.");
            try {
                if (player.hasPermissions(2)) {
                    landing = findLanding(player.serverLevel(), player.blockPosition());
                } else {
                    failure = tr("当前玩家缺少定位或传送权限。", "Missing locate or teleport permission.");
                }
            } catch (RuntimeException e) {
                LogUtils.getLogger().warn("Stronghold lookup failed", e);
                failure = tr("读取当前世界的要塞数据失败。", "Could not read stronghold data.");
            }
            BlockPos target = landing;
            String message = failure;
            game.execute(() -> {
                if (game.player != clientPlayer || game.level != clientLevel || game.getSingleplayerServer() != server) return;
                if (target == null) {
                    clientPlayer.displayClientMessage(Component.literal("[AI] " + message), false);
                    return;
                }
                clientPlayer.connection.sendCommand(teleportCommand(target));
            });
        });
    }

    static String teleportCommand(BlockPos target) {
        return "teleport @s " + (target.getX() + 0.5) + " " + target.getY() + " " + (target.getZ() + 0.5);
    }

    private static BlockPos findLanding(ServerLevel level, BlockPos origin) {
        var strongholds = level.registryAccess().registryOrThrow(Registries.STRUCTURE).getTag(StructureTags.EYE_OF_ENDER_LOCATED);
        if (strongholds.isEmpty() || strongholds.get().size() == 0) return null;
        var found = level.getChunkSource().getGenerator().findNearestMapStructure(
                level, strongholds.get(), origin, 100, false);
        if (found == null) return null;
        var starts = level.structureManager().startsForStructure(new ChunkPos(found.getFirst()),
                structure -> structure == found.getSecond().value());
        for (var start : starts) {
            for (var piece : start.getPieces().stream().limit(12).toList()) {
                BlockPos landing = roomFloor(level, piece.getBoundingBox());
                if (landing != null) return landing;
            }
        }
        return null;
    }

    private static BlockPos roomFloor(ServerLevel level, BoundingBox box) {
        BlockPos center = box.getCenter();
        for (int x = Math.max(box.minX() + 1, center.getX() - 3); x <= Math.min(box.maxX() - 1, center.getX() + 3); x++) {
            for (int z = Math.max(box.minZ() + 1, center.getZ() - 3); z <= Math.min(box.maxZ() - 1, center.getZ() + 3); z++) {
                for (int y = box.minY() + 1; y < box.maxY(); y++) {
                    BlockPos feet = new BlockPos(x, y, z);
                    BlockPos floor = feet.below();
                    if (level.getWorldBorder().isWithinBounds(feet) && level.isEmptyBlock(feet)
                            && level.isEmptyBlock(feet.above()) && level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)) {
                        return feet;
                    }
                }
            }
        }
        return null;
    }
}

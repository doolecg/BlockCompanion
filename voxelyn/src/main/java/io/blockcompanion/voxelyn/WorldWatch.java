package io.blockcompanion.voxelyn;

import io.blockcompanion.client.BlockCompanionClient;
import io.blockcompanion.client.LoadedPlacement;
import io.blockcompanion.client.StateMapper;
import io.blockcompanion.core.compare.Compare;
import io.blockcompanion.core.model.BlockState;
import io.blockcompanion.core.model.Box;
import io.blockcompanion.core.placement.Placement;
import io.blockcompanion.core.progress.ProgressTracker;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.voxelyn.api.client.ClientLifecycleEvents;
import net.voxelyn.api.event.EventBus;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Tells the shared client which world sections and which single blocks changed. Voxelyn names only the changed sections,
 * so the changed blocks are found by comparing a section with what the build progress last saw there.
 */
final class WorldWatch {
    private static ClientLevel level;
    private static boolean smoothLight;

    private WorldWatch() {
    }

    static void listen(EventBus events) {
        events.listen(ClientLifecycleEvents.BlocksChanged.class, e -> {
            e.sections().forEach((long s) -> blocksChanged(e.level(), SectionPos.x(s), SectionPos.y(s), SectionPos.z(s)));
            markDirty(e.sections(), 1);
        });
        events.listen(ClientLifecycleEvents.LightChanged.class, e -> markDirty(e.sections(), 0));
        // Ghosts next to a chunk that arrives join its blocks, so the chunks around it count too, as for the game's own meshes.
        events.listen(ClientLifecycleEvents.ChunkLoaded.class, e -> {
            ChunkPos at = e.chunk().getPos();
            for (int x = at.x() - 1; x <= at.x() + 1; x++)
                for (int z = at.z() - 1; z <= at.z() + 1; z++)
                    for (int y = e.level().getMinSectionY(); y <= e.level().getMaxSectionY(); y++) BlockCompanionClient.onWorldSectionDirty(x, y, z);
        });
    }

    /** Every client tick: another world, or smooth lighting switched, makes every ghost mesh stale. */
    static void tick(Minecraft mc) {
        boolean smooth = mc.options.ambientOcclusion().get();
        if (mc.level == level && smooth == smoothLight) return;
        level = mc.level;
        smoothLight = smooth;
        BlockCompanionClient.onAllChanged();
    }

    private static void markDirty(LongSet sections, int around) {
        if (BlockCompanionClient.placements().isEmpty()) return;
        sections.forEach((long s) -> {
            for (int x = -around; x <= around; x++)
                for (int y = -around; y <= around; y++)
                    for (int z = -around; z <= around; z++)
                        BlockCompanionClient.onWorldSectionDirty(SectionPos.x(s) + x, SectionPos.y(s) + y, SectionPos.z(s) + z);
        });
    }

    private static void blocksChanged(ClientLevel level, int sx, int sy, int sz) {
        if (!level.hasChunk(sx, sz)) return;
        // Two placements can overlap; a block they share is reported once.
        Set<BlockPos> changed = new LinkedHashSet<>();
        for (LoadedPlacement lp : BlockCompanionClient.placements()) {
            ProgressTracker tracker = lp.progress().tracker();
            // Before its first scan nothing is known about a section, so every block in it would look new.
            if (tracker == null || !BlockCompanionClient.here(lp) || !tracker.matches(lp.placement) || !tracker.sectionLoaded(sx, sy, sz)) continue;
            Box box = tracker.box();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int y = Math.max(sy << 4, box.minY()); y <= Math.min((sy << 4) + 15, box.maxY()); y++)
                for (int z = Math.max(sz << 4, box.minZ()); z <= Math.min((sz << 4) + 15, box.maxZ()); z++)
                    for (int x = Math.max(sx << 4, box.minX()); x <= Math.min((sx << 4) + 15, box.maxX()); x++) {
                        BlockState have = StateMapper.toCore(level.getBlockState(pos.set(x, y, z)));
                        if (differs(tracker.status(x, y, z), lp.placement, x, y, z, have)) changed.add(pos.immutable());
                    }
        }
        for (BlockPos pos : changed) BlockCompanionClient.onBlockChanged(pos, level.getBlockState(pos));
    }

    /** Whether a block no longer has the status it was last seen with (the same rules as the tracker's own). */
    private static boolean differs(ProgressTracker.Status seen, Placement placement, int x, int y, int z, BlockState have) {
        return switch (seen) {
            case NONE -> !Compare.isAirLike(have);
            case EXTRA -> Compare.isAirLike(have);
            case UNKNOWN -> false;
            case MISSING, CORRECT, WRONG -> seen != switch (Compare.classify(placement.stateAt(x, y, z), have)) {
                case CORRECT -> ProgressTracker.Status.CORRECT;
                case WRONG -> ProgressTracker.Status.WRONG;
                case EXTRA, EMPTY, MISSING -> ProgressTracker.Status.MISSING;
            };
        };
    }
}

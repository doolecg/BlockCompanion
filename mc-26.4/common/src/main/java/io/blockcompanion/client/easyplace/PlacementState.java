package io.blockcompanion.client.easyplace;

import io.blockcompanion.mixin.BlockItemInvoker;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;

/** Which state a click with a block item would place. On its own because the Voxelyn build has no mixins and swaps it. */
final class PlacementState {
    private PlacementState() {
    }

    static BlockState of(BlockItem item, BlockPlaceContext context) {
        return ((BlockItemInvoker) item).blockcompanion$placementState(context);
    }
}

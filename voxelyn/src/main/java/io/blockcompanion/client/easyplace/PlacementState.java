package io.blockcompanion.client.easyplace;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;

/** Which state a click with a block item would place. The access widener opens the method. */
final class PlacementState {
    private PlacementState() {
    }

    static BlockState of(BlockItem item, BlockPlaceContext context) {
        return item.getPlacementState(context);
    }
}

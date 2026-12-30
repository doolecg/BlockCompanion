package io.blockcompanion.voxelyn;

import io.blockcompanion.network.SyncPayload;
import io.blockcompanion.server.ModSyncServer;
import net.voxelyn.api.ModContext;
import net.voxelyn.api.ModInitializer;
import net.voxelyn.api.event.PlayerEvents;
import net.voxelyn.api.event.ServerEvents;

/**
 * Both sides: registers the {@code blockcompanion:main} payload and runs the shared space on the server (dedicated, or
 * the integrated one). The client's part is in {@link BlockCompanionVoxelynClient}.
 */
public final class BlockCompanionVoxelyn implements ModInitializer {
    @Override
    public void onInitialize(ModContext ctx) {
        ctx.network().playToServer(SyncPayload.TYPE, SyncPayload.CODEC, (payload, player) -> ModSyncServer.receive(player, payload.data()));
        ctx.network().playToClient(SyncPayload.TYPE, SyncPayload.CODEC);

        String version = ctx.mod().version();
        ctx.events().listen(ServerEvents.Started.class, e -> ModSyncServer.start(e.server(), "BlockCompanion-Voxelyn " + version, "voxelyn", version));
        ctx.events().listen(ServerEvents.Stopping.class, e -> ModSyncServer.stop());
        ctx.events().listen(ServerEvents.TickEnd.class, e -> ModSyncServer.tick());
        ctx.events().listen(PlayerEvents.Left.class, e -> ModSyncServer.leave(e.player().getUUID()));
    }
}

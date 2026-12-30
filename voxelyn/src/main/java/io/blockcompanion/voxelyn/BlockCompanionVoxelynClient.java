package io.blockcompanion.voxelyn;

import com.mojang.blaze3d.platform.InputConstants;
import io.blockcompanion.client.BlockCompanionClient;
import io.blockcompanion.client.Keys;
import io.blockcompanion.client.Tutorial;
import io.blockcompanion.client.screen.SettingsScreen;
import io.blockcompanion.network.ClientSync;
import io.blockcompanion.network.SyncNetwork;
import io.blockcompanion.network.SyncPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.voxelyn.api.client.ClientContext;
import net.voxelyn.api.client.ClientEvents;
import net.voxelyn.api.client.ClientLifecycleEvents;
import net.voxelyn.api.client.ClientModInitializer;
import net.voxelyn.api.client.hud.HudPlacement;
import net.voxelyn.api.client.input.InputEvents;
import net.voxelyn.api.client.render.WorldRenderEvents;
import net.voxelyn.api.data.ReloadContext;
import net.voxelyn.api.data.ReloadListener;
import net.voxelyn.api.event.EventBus;

/** Client: registers the keys and forwards ticks, input, world changes, world submits and the HUD to the shared client. */
public final class BlockCompanionVoxelynClient implements ClientModInitializer {
    /** The click going on was taken: vanilla asks for each hand, and the shared client decides once, for the main hand. */
    private static boolean useTaken;

    @Override
    public void onInitializeClient(ClientContext ctx) {
        BlockCompanionClient.setPlatform("voxelyn", ctx.mod().version());
        Keys.create(KeyMapping.Category::new).forEach(ctx::keyMapping);
        ctx.configScreen(SettingsScreen::new);

        EventBus events = ctx.events();
        // The game folder isn't known yet while entry points run.
        events.listen(ClientLifecycleEvents.Started.class, e -> BlockCompanionClient.init());
        events.listen(ClientLifecycleEvents.Stopping.class, e -> BlockCompanionClient.onClientStopping());
        events.listen(ClientEvents.TickEnd.class, e -> {
            WorldWatch.tick(e.minecraft());
            BlockCompanionClient.onClientTick(e.minecraft());
            ClientSync.tick(e.minecraft());
        });
        events.listen(WorldRenderEvents.Submit.class, e -> BlockCompanionClient.onSubmitWorld(e.state(), e.collector(), e.poseStack()));
        ctx.hud().add(id("layers"), HudPlacement.top(), (graphics, frame) -> BlockCompanionClient.onRenderHud(graphics));

        input(events);
        WorldWatch.listen(events);
        ctx.resourceReloadListener(id("ghosts"), new ReloadListener<Void>() {
            @Override
            public Void prepare(ReloadContext context) {
                return null;
            }

            @Override
            public void apply(Void nothing, ReloadContext context) {
                BlockCompanionClient.onAllChanged();
            }
        });

        ctx.network().receivePlay(SyncPayload.TYPE, (payload, context) -> ClientSync.receive(payload.data()));
        SyncNetwork.canSendToServer = () -> ctx.network().canSend(SyncPayload.TYPE);

        events.listen(ClientEvents.ScreenInit.class, e -> {
            if (e.screen() instanceof TitleScreen title) addTutorialButton(title, e);
        });
    }

    private static void input(EventBus events) {
        // Ctrl with the undo and redo keys, taken before the game sees them, so Ctrl+Y doesn't also press the lock key.
        events.listen(InputEvents.Key.class, e -> {
            if (e.action() == InputConstants.RELEASE) return;
            // Enter skips a step of the tutorial.
            if (e.action() == InputConstants.PRESS && Tutorial.onKey(e.key().key())) e.cancel();
            else if (BlockCompanionClient.onUndoKey(Keys.UNDO.matches(e.key()), Keys.REDO.matches(e.key()), e.key().hasControlDownWithQuirk(),
                    e.key().hasShiftDown())) e.cancel();
        });
        events.listen(InputEvents.MouseScroll.class, e -> {
            if (BlockCompanionClient.onScroll(e.vertical())) e.cancel();
        });
        events.listen(InputEvents.Use.class, e -> {
            if (e.hand() == InteractionHand.MAIN_HAND) useTaken = BlockCompanionClient.onUseItem();
            if (useTaken) e.cancel();
        });
        events.listen(InputEvents.PickBlock.class, e -> {
            if (BlockCompanionClient.onPickBlock()) e.cancel();
        });
        events.listen(InputEvents.Attack.class, e -> {
            if (!BlockCompanionClient.onAttack()) return;
            e.cancel();
            releaseAttack(Minecraft.getInstance());
        });
        // Holding the button goes on mining without an event. The tool never mines, so the button is let go instead.
        events.listen(ClientLifecycleEvents.FrameStart.class, e -> {
            if (e.minecraft().options.keyAttack.isDown() && e.minecraft().player != null && BlockCompanionClient.blocksMining()) {
                releaseAttack(e.minecraft());
            }
        });
    }

    private static void releaseAttack(Minecraft mc) {
        KeyMapping attack = mc.options.keyAttack;
        attack.setDown(false);
        // With the "toggle attack" option only another press lets go.
        if (attack.isDown()) attack.setDown(true);
    }

    /** A "BlockCompanion tutorial" button on the title screen, right under the Realms button. */
    private static void addTutorialButton(TitleScreen screen, ClientEvents.ScreenInit e) {
        // Find the Realms button (its text is the "menu.online" translation).
        AbstractWidget realms = null;
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget widget && widget.getMessage().getContents() instanceof TranslatableContents text
                    && text.getKey().equals("menu.online")) {
                realms = widget;
            }
        }

        // Without a Realms button (a demo game, say), the button goes in the top left corner instead.
        int x = 6, y = 6, width = 130;
        if (realms != null) {
            x = screen.width / 2 - 100;
            y = realms.getY() + 24;
            width = 200;
            // Everything under the Realms button (Options, Quit and the small icon buttons) moves down one row to make room.
            for (GuiEventListener child : screen.children()) {
                if (child instanceof AbstractWidget widget && widget.getY() >= y) widget.setY(widget.getY() + 24);
            }
        }

        // Opens the tutorial world (made the first time), where a step-by-step tutorial starts.
        e.addWidget(Button.builder(Component.literal("BlockCompanion tutorial"), b -> Tutorial.open(screen))
                .bounds(x, y, width, 20)
                .tooltip(Tooltip.create(Component.literal("Learn BlockCompanion step by step, in a world made for it.")))
                .build());
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("blockcompanion", path);
    }
}

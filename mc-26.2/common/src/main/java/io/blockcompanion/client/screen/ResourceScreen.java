package io.blockcompanion.client.screen;

import io.blockcompanion.client.BlockCompanionClient;
import io.blockcompanion.client.LoadedPlacement;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Materials (key N, or Materials on the schematic screen): the {@link ResourceList} of what the build still needs, what
 * you have and what is still to get. Simple mode is a narrow list of those two numbers; Advanced is wide, with To place
 * and a bar per row. Counts follow the build progress, the inventory and the linked chests by themselves.
 */
public final class ResourceScreen extends Screen {
    private final Screen parent;
    private LoadedPlacement placement;
    private ResourceList list;
    /** Only the visible layers instead of the whole schematic. */
    private boolean visibleOnly;
    /** Finished items (every block placed) show too; remembered while the game runs. */
    private static boolean showFinished;
    private int panelX, panelY, panelW, panelH;

    public ResourceScreen(Screen parent, LoadedPlacement placement) {
        super(Component.translatable("blockcompanion.resources.title"));
        this.parent = parent;
        this.placement = placement;
    }

    @Override
    protected void init() {
        int m = Math.max(8, Math.min(24, width * 3 / 100));
        panelW = BlockCompanionClient.config().advanced ? Math.min(width - 2 * m, 560) : Math.min(width - 2 * m, 380);
        panelX = (width - panelW) / 2;
        panelY = Ui.TITLE_H + 22;
        panelH = height - 30 - panelY;
        list = new ResourceList(minecraft, panelX + 3, panelY + 14, panelW - 6, panelH - 17);
        list.showFinished(showFinished);
        addRenderableWidget(list);

        List<LoadedPlacement> all = BlockCompanionClient.placements();
        if (placement == null || !all.contains(placement)) placement = all.isEmpty() ? null : all.get(0);
        boolean pick = all.size() > 1;
        int n = pick ? 4 : 3, w = Math.min(110, (width - 2 * Ui.PAD - (n - 1) * Ui.GAP) / n), y = height - 25;
        int x = width / 2 - (n * w + (n - 1) * Ui.GAP) / 2;
        if (pick) {
            CycleButton<LoadedPlacement> which = addRenderableWidget(CycleButton.<LoadedPlacement>builder(lp -> Component.literal(lp.shortName()), placement)
                    .withValues(all).displayOnlyValue()
                    .withTooltip(lp -> Tooltip.create(Component.literal("Which loaded schematic to count. Click for the next one.")))
                    .create(x, y, w, 20, Component.empty(), (b, lp) -> {
                        placement = lp;
                        recount();
                    }));
            x += w + Ui.GAP;
        }
        addRenderableWidget(CycleButton.booleanBuilder(Component.literal("Visible layers"), Component.literal("Whole build"), visibleOnly)
                .displayOnlyValue()
                .withTooltip(v -> Tooltip.create(Component.literal("Count the whole build, or only the layers you are showing.")))
                .create(x, y, w, 20, Component.empty(), (b, v) -> {
                    visibleOnly = v;
                    recount();
                }));
        addRenderableWidget(CycleButton.booleanBuilder(Component.literal("Finished: Shown"), Component.literal("Finished: Hidden"), showFinished)
                .displayOnlyValue()
                .withTooltip(v -> Tooltip.create(Component.literal("Items with every block placed: hidden, or shown at the end.")))
                .create(x + (w + Ui.GAP), y, w, 20, Component.empty(), (b, v) -> {
                    showFinished = v;
                    list.showFinished(v);
                }));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(x + 2 * (w + Ui.GAP), y, w, 20).build());
        recount();
    }

    private void recount() {
        list.count(placement, visibleOnly);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.panel(g, panelX, panelY, panelW, panelH);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        String name = placement == null ? "nothing loaded" : placement.shortName();
        Ui.titleBar(g, font, Component.literal("Materials: " + name), "", width);
        Ui.centered(g, font, list.summary(), width / 2, Ui.TITLE_H + 7, Ui.MUTED);
        list.headings(g, panelY + 4);
        if (list.children().isEmpty()) {
            Ui.centered(g, font, list.total() == 0 ? "Nothing to count" : list.placed() >= list.total() ? "Everything is placed"
                    : "Only finished items left: Finished: Shown lists them", width / 2, list.getY() + 10, Ui.GOOD);
        }
    }

    @Override
    public void tick() {
        super.tick();
        list.tick();
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

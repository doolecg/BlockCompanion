package io.blockcompanion.client.screen;

import io.blockcompanion.client.BlockCompanionClient;
import io.blockcompanion.client.LoadedPlacement;
import io.blockcompanion.client.autobuild.AutoBuildClient;
import io.blockcompanion.core.autobuild.AutoBuildOptions;
import io.blockcompanion.core.sync.Features;
import io.blockcompanion.core.sync.Message;
import io.blockcompanion.core.sync.SyncClient;
import io.blockcompanion.network.ClientSync;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The AutoBuild dialog, opened from the schematic screen: what AutoBuild does, whether it can start, its options and
 * Start. Simple mode shows the three main options (speed, blocks in the way, order) and More options... for the rest;
 * Advanced shows all seven and Save as default. Options change this session's builds (a running one at once); Cancel
 * puts back what they were when the dialog opened.
 */
public final class AutoBuildScreen extends Screen {
    private static final int ROW = 24, CONTROL_W = 130;
    /** The main options, in the dialog's order. */
    private static final List<String> MAIN = List.of("Speed", "Blocks in the way", "Order");

    private final Screen parent;
    private final LoadedPlacement placement;
    private final AutoBuildOptions before;
    private final boolean beforeHeld;
    /** More options... was pressed (always on in Advanced). */
    private boolean all;
    private int px, py, pw, ph, rowsY;
    private final List<AutoBuildRows.Row> shown = new ArrayList<>();
    private Button start;
    private String tipFor;
    private String readyLine = "";
    private int readyColor = Ui.MUTED;

    public AutoBuildScreen(Screen parent, LoadedPlacement placement) {
        super(Component.literal("AutoBuild"));
        this.parent = parent;
        this.placement = placement;
        this.before = AutoBuildClient.options();
        this.beforeHeld = AutoBuildClient.onlyHeld();
    }

    private static Features features() {
        SyncClient s = ClientSync.client();
        return s == null || !s.serverPresent() ? null : s.features();
    }

    private String describe() {
        return "The server places what is missing, taking each item from your linked chests.";
    }

    @Override
    protected void init() {
        boolean advanced = BlockCompanionClient.config().advanced;
        if (advanced) all = true;
        shown.clear();
        List<AutoBuildRows.Row> rows = AutoBuildRows.rows(AutoBuildClient.options(), AutoBuildClient.onlyHeld(), features(),
                (o, held) -> AutoBuildClient.setOptions(o, held, placement));
        for (String name : MAIN) for (AutoBuildRows.Row r : rows) if (r.name().equals(name)) shown.add(r);
        if (all) for (AutoBuildRows.Row r : rows) if (!r.main()) shown.add(r);

        pw = Math.min(width - 2 * Ui.PAD, advanced ? 320 : 300);
        int descLines = font.split(Component.literal(describe()), pw - 16).size();
        ph = 8 + 12 + descLines * 10 + 4 + 12 + 6 + shown.size() * ROW + 4 + 20 + 8;
        px = (width - pw) / 2;
        py = Math.max(2, (height - ph) / 2);
        rowsY = py + 8 + 12 + descLines * 10 + 4 + 12 + 6;

        int cw = Math.min(CONTROL_W, (pw - 16) / 2);
        for (int i = 0; i < shown.size(); i++) {
            AutoBuildRows.Row r = shown.get(i);
            var c = r.control();
            c.setX(px + pw - 8 - cw);
            c.setY(rowsY + i * ROW + 2);
            c.setWidth(cw);
            c.setTooltip(Tooltip.create(Component.literal(r.description())));
            addRenderableWidget(c);
        }

        int by = py + ph - 28, bw = (pw - 16 - 2 * Ui.GAP) / 3, x = px + 8;
        if (all) {
            addRenderableWidget(Ui.button("Save as default", "These become the defaults in Settings, for every build from now on.", x, by, bw, b -> {
                BlockCompanionClient.config().setAutoBuildDefaults(AutoBuildClient.options(), AutoBuildClient.onlyHeld());
                BlockCompanionClient.configChanged();
                BlockCompanionClient.actionBar("AutoBuild defaults saved");
            }));
        } else {
            addRenderableWidget(Ui.button("More options...", "Ignore air, skip missing items, a radius around you, only one kind of block.",
                    x, by, bw, b -> {
                        all = true;
                        rebuildWidgets();
                    }));
        }
        addRenderableWidget(Ui.button("Cancel", "Close, with the options as they were.", x + bw + Ui.GAP, by, bw, b -> {
            AutoBuildClient.setOptions(before, beforeHeld, placement);
            onClose();
        }));
        start = addRenderableWidget(Ui.button("Start", null, x + 2 * (bw + Ui.GAP), by, pw - 16 - 2 * (bw + Ui.GAP), b -> {
            if (!AutoBuildClient.active(placement)) AutoBuildClient.start(placement);
            onClose();
        }));
        tipFor = null;
        update();
    }

    /** Start (or Done while it runs) and the line over the options: ready, why not, or how far it is. */
    private void update() {
        if (start == null) return;
        Message.AutoBuildStatus st = AutoBuildClient.status(placement);
        boolean running = st != null && !st.state().over();
        int w = pw - 16;
        if (running) {
            start.setMessage(Component.literal("Done"));
            start.active = true;
            readyLine = Ui.fit(font, AutoBuildClient.line(st) + " · changes apply at once", w);
            readyColor = Ui.ACCENT;
            return;
        }
        start.setMessage(Component.literal("Start"));
        AutoBuildClient.Readiness r = AutoBuildClient.check(placement);
        start.active = r.canStart();
        if (!r.tip().equals(tipFor)) {
            tipFor = r.tip();
            start.setTooltip(Tooltip.create(Component.literal(r.tip())));
        }
        readyLine = Ui.fit(font, r.canStart() ? String.format(Locale.ROOT, "Ready: %,d %s, %s", r.blocks(), r.blocks() == 1 ? "block" : "blocks",
                AutoBuildClient.effective().describe()) : r.tip(), w);
        readyColor = r.canStart() ? Ui.GOOD : Ui.MUTED;
    }

    @Override
    public void tick() {
        super.tick();
        update();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        g.fill(px, py, px + pw, py + ph, 0xFF16181D);
        Ui.panel(g, px, py, pw, ph);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int x = px + 8, w = pw - 16, y = py + 8;
        String name = placement == null ? "no schematic" : placement.shortName();
        Ui.shadowed(g, font, Ui.fit(font, "AutoBuild: " + name, w), x, y, Ui.TEXT);
        y += 12;
        y += Ui.wrapped(g, font, Component.literal(describe()), x, y, w, Ui.MUTED, 4) + 4;
        Ui.text(g, font, readyLine, x, y, readyColor);
        for (int i = 0; i < shown.size(); i++) {
            int ry = rowsY + i * ROW;
            Ui.text(g, font, Ui.fit(font, shown.get(i).name(), w - Math.min(CONTROL_W, w / 2) - 8), x, ry + 8, Ui.TEXT);
        }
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

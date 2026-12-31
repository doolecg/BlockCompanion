package io.blockcompanion.client.screen;

import net.minecraft.Util;
import io.blockcompanion.client.BlockCompanionClient;
import io.blockcompanion.client.ClientConfig;
import io.blockcompanion.client.LoadedPlacement;
import io.blockcompanion.client.autobuild.AutoBuildClient;
import io.blockcompanion.client.chests.ChestTracker;
import io.blockcompanion.client.hud.Bars;
import io.blockcompanion.client.link.ClientLink;
import io.blockcompanion.core.autobuild.AutoBuildJob;
import io.blockcompanion.core.library.SchematicLibrary;
import io.blockcompanion.core.link.GameLink;
import io.blockcompanion.core.placement.PlacementLock;
import io.blockcompanion.core.progress.ProgressTracker;
import io.blockcompanion.core.project.BdProject;
import io.blockcompanion.core.sync.Features;
import io.blockcompanion.core.sync.Message;
import io.blockcompanion.core.sync.Permission;
import io.blockcompanion.core.sync.SchematicInfo;
import io.blockcompanion.core.sync.SharedPlacement;
import io.blockcompanion.core.sync.SyncClient;
import io.blockcompanion.network.ClientSync;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The schematic screen (key B), one screen: on the left what is loaded in this world and the files on this computer
 * (or, on a server with BlockCompanion, what is shared there); on the right the picked one, with what you do to it, and
 * Materials and AutoBuild at the bottom. Simple mode shows what you act on; Advanced adds coordinates, counts, the
 * View and Live buttons and the BlockDesigner link.
 */
public final class LibraryScreen extends Screen {
    /** The lock presets the Lock button steps through. */
    private enum LockPreset {
        NONE("Off", Set.of()),
        POSITION("Position", EnumSet.of(PlacementLock.POSITION)),
        PLACE("In place", PlacementLock.IN_PLACE),
        ALL("Everything", PlacementLock.ALL),
        CUSTOM("Custom", Set.of());

        final String label;
        final Set<PlacementLock> locks;

        LockPreset(String label, Set<PlacementLock> locks) {
            this.label = label;
            this.locks = locks;
        }

        static LockPreset of(Set<PlacementLock> locks) {
            for (LockPreset p : values()) if (p != CUSTOM && p.locks.equals(locks)) return p;
            return CUSTOM;
        }

        LockPreset next() {
            return switch (this) {
                case NONE -> POSITION;
                case POSITION -> PLACE;
                case PLACE -> ALL;
                case ALL, CUSTOM -> NONE;
            };
        }
    }

    private static final String LOCK_TIP = "Click to step through: Off (scroll moves and turns it), Position (it can't be moved), "
            + "In place (it can't be moved, turned or mirrored), Everything (the layer view is locked too). "
            + "If you shared it, nobody else can move it either.";

    private static boolean lastServer;

    private final Screen parent;
    /** The list shows the server's shared space instead of this computer. */
    private boolean server;
    private boolean advanced;
    /** The two panels: list on the left, the picked one on the right. */
    private int lx, rx, top, bottom, lw, rw;

    // Left, this computer
    private Rows rows;
    private String error;
    private Button loadButton, deleteButton, unloadButton, folderButton;
    // Left, server
    private SharedList shared;
    private boolean switchShown;
    private Button shareButton, sharedLoad, sharedLock, sharedDelete, sharedUnlink;
    // Right
    private final List<Button> placementButtons = new ArrayList<>();
    private Button hereButton, turnButton, mirrorButton, lockButton, viewButton, liveButton;
    private Button linkButton, sendButton, editButton, materialsButton, autoButton, pauseButton, stopButton;
    /** Where the right panel's lines and buttons go, worked out in init. */
    private int actionsY, linkY;
    /** The link state the Start link / Get project tooltip was made for. */
    private ClientLink.State linkTipFor;
    /** The AutoBuild line over the bottom buttons while a build runs, worked out each tick. */
    private String autoLine = "";
    private int autoLineColor = Ui.MUTED;

    /** Layer lists of projects, read once per file version. */
    private final Map<String, String> projectInfo = new HashMap<>();

    public LibraryScreen(Screen parent) {
        this(parent, lastServer);
    }

    public LibraryScreen(Screen parent, boolean server) {
        super(Component.translatable("blockcompanion.library.title"));
        this.parent = parent;
        this.server = server;
    }

    private static SyncClient sync() {
        return ClientSync.client();
    }

    private static boolean serverPresent() {
        SyncClient s = sync();
        return s != null && s.serverPresent();
    }

    // ---- layout -----------------------------------------------------------------------------------------------------

    @Override
    protected void init() {
        advanced = BlockCompanionClient.config().advanced;
        rows = null;
        shared = null;
        loadButton = deleteButton = unloadButton = folderButton = null;
        shareButton = sharedLoad = sharedLock = sharedDelete = sharedUnlink = null;
        hereButton = turnButton = mirrorButton = lockButton = viewButton = liveButton = null;
        linkButton = sendButton = editButton = materialsButton = autoButton = pauseButton = stopButton = null;
        placementButtons.clear();
        linkTipFor = null;

        int m = Math.max(8, Math.min(24, width * 3 / 100));
        top = Ui.TITLE_H + 6;
        bottom = height - 30;
        lw = (width - 2 * m - 8) * 42 / 100;
        lx = m;
        rx = lx + lw + 8;
        rw = width - m - rx;

        // This computer / Server: only where the server has BlockCompanion.
        switchShown = server || serverPresent();
        int listTop = top + 4;
        if (switchShown) {
            int w = (lw - 12 - Ui.GAP) / 2;
            Button local = addRenderableWidget(Ui.button("This computer", "Schematics in your blockcompanion/schematics folder.", lx + 6, top + 6, w,
                    b -> setServer(false)));
            local.active = server;
            Button srv = addRenderableWidget(Ui.button("Server", "Schematics and placements shared on this server.", lx + 6 + w + Ui.GAP, top + 6, w,
                    b -> setServer(true)));
            srv.active = !server;
            listTop = top + 30;
        }
        if (server) initShared(listTop);
        else initLocal(listTop);
        initRight();

        // The footer: settings and the mode on the left, done on the right.
        int by = height - 25, bw = Math.min(80, (width - 2 * Ui.PAD - 2 * Ui.GAP) / 4);
        addRenderableWidget(Ui.button("Settings", "Every BlockCompanion option.", Ui.PAD, by, bw,
                b -> minecraft.setScreen(new SettingsScreen(this))));
        addRenderableWidget(modeButton(Ui.PAD + bw + Ui.GAP, by, Math.min(110, bw + 30), this::rebuildWidgets));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(width - Ui.PAD - bw, by, bw, 20).build());
        updateButtons();
    }

    /** "Mode: Simple" / "Mode: Advanced": switches how much the screens show, then calls {@code after}. */
    static Button modeButton(int x, int y, int w, Runnable after) {
        ClientConfig c = BlockCompanionClient.config();
        return Ui.button("Mode: " + (c.advanced ? "Advanced" : "Simple"), "Simple shows what you act on. Advanced adds every count, "
                + "coordinate and option: in the schematic screen, Materials, AutoBuild, the HUD and Settings.", x, y, w, b -> {
            c.advanced = !c.advanced;
            BlockCompanionClient.configChanged();
            after.run();
        });
    }

    private void setServer(boolean on) {
        server = on;
        lastServer = on;
        rebuildWidgets();
    }

    // ---- left: this computer ----------------------------------------------------------------------------------------

    private void initLocal(int listTop) {
        int by = bottom - 26;
        rows = new Rows(minecraft, lw - 6, by - 4 - listTop, listTop);
        rows.setX(lx + 3);
        addRenderableWidget(rows);
        int half = (lw - 12 - Ui.GAP) / 2, x = lx + 6;
        loadButton = addRenderableWidget(Ui.button("Load", "Load it in front of you (the others stay loaded).", x, by, half, b -> loadSelected()));
        deleteButton = addRenderableWidget(Ui.button("Delete", "Deletes the file from the schematic folder (asks first).", x + half + Ui.GAP, by,
                half, b -> deleteSelected()));
        unloadButton = addRenderableWidget(Ui.button("Unload", "Removes it from this world. The file stays.", x, by, half, b -> {
            LoadedPlacement lp = shownPlacement();
            if (lp == null) return;
            BlockCompanionClient.unload(lp, true);
            BlockCompanionClient.actionBar("Unloaded " + lp.shortName());
            fillRows(null);
        }));
        folderButton = addRenderableWidget(Ui.button("Open folder", "Opens blockcompanion/schematics.", x + half + Ui.GAP, by, half,
                b -> Util.getPlatform().openFile(BlockCompanionClient.library().root().toFile())));
        fillRows(BlockCompanionClient.active());
    }

    /** Reads the folder again and fills the list, keeping (or picking) {@code select}. */
    private void fillRows(Object select) {
        Object keep = select != null ? select : rows.selectedRow();
        List<SchematicLibrary.Entry> files;
        try {
            files = BlockCompanionClient.library().list();
            error = null;
        } catch (IOException e) {
            files = List.of();
            error = e.getMessage();
        }
        rows.fill(BlockCompanionClient.placements(), files, keep);
        updateButtons();
    }

    private SchematicLibrary.Entry selectedFile() {
        return rows != null && rows.selectedRow() instanceof SchematicLibrary.Entry e ? e : null;
    }

    private void loadSelected() {
        SchematicLibrary.Entry e = selectedFile();
        if (e == null) return;
        if (BlockCompanionClient.load(e.name())) fillRows(BlockCompanionClient.active());
    }

    /** The placements in this world loaded from a library file. */
    private static List<LoadedPlacement> loadedFrom(String name) {
        return BlockCompanionClient.placements().stream().filter(lp -> lp.name().equals(name)).toList();
    }

    private void deleteSelected() {
        SchematicLibrary.Entry entry = selectedFile();
        if (entry == null) return;
        int copies = loadedFrom(entry.name()).size();
        Component message = Component.literal("The file is removed from blockcompanion/schematics for good"
                + (copies > 0 ? ", and the " + (copies == 1 ? "copy" : copies + " copies") + " loaded in this world unloaded." : "."));
        minecraft.setScreen(new ConfirmScreen(ok -> {
            if (ok) {
                for (LoadedPlacement lp : loadedFrom(entry.name())) BlockCompanionClient.unload(lp, true);
                try {
                    Files.deleteIfExists(entry.path());
                    BlockCompanionClient.actionBar("Deleted " + entry.name());
                } catch (IOException ex) {
                    BlockCompanionClient.actionBar("Could not delete " + entry.name() + ": " + ex.getMessage());
                }
            }
            minecraft.setScreen(this);
        }, Component.literal("Delete " + entry.name() + "?"), message));
    }

    // ---- left: server -----------------------------------------------------------------------------------------------

    private void initShared(int listTop) {
        int y2 = bottom - 26, y1 = y2 - 24;
        shared = new SharedList(minecraft, lw - 6, y1 - 4 - listTop, listTop);
        shared.setX(lx + 3);
        addRenderableWidget(shared);
        int x = lx + 6, half = (lw - 12 - Ui.GAP) / 2, third = (lw - 12 - 2 * Ui.GAP) / 3;
        sharedLoad = addRenderableWidget(Ui.button("Load", "Load the selected shared placement (and follow it) or schematic.", x, y1, half,
                b -> loadShared()));
        shareButton = addRenderableWidget(Ui.button("Share mine", "Share the selected loaded schematic with everyone on the server.",
                x + half + Ui.GAP, y1, half, b -> sync().shareCurrent()));
        sharedLock = addRenderableWidget(Ui.button("Lock", "Lock or unlock the shared placement for everyone.", x, y2, third, b -> {
            if (shared.selected() instanceof SharedPlacement p) sync().setLocked(p.id(), !p.locked());
        }));
        sharedDelete = addRenderableWidget(Ui.button("Delete", "Remove it from the server.", x + third + Ui.GAP, y2, third, b -> {
            Object sel = shared.selected();
            if (sel instanceof SharedPlacement p) sync().deletePlacement(p.id());
            else if (sel instanceof SchematicInfo s) sync().deleteSchematic(s.hash());
            shared.setSelected(null);
        }));
        sharedUnlink = addRenderableWidget(Ui.button("Unlink", "Stop following the shared placement.", x + 2 * (third + Ui.GAP), y2, third, b -> {
            sync().releaseEditLock();
            sync().unlink();
            refresh();
        }));
        refresh();
    }

    /** Called when anything on the server changes: the shared list again, and the source buttons once a server answers. */
    public void refresh() {
        if (!switchShown && serverPresent()) {
            rebuildWidgets();
            return;
        }
        if (shared != null) shared.rebuild();
        updateButtons();
    }

    private void loadShared() {
        SyncClient s = sync();
        Object sel = shared.selected();
        if (sel instanceof SharedPlacement p) s.load(p.id());
        else if (sel instanceof SchematicInfo i) s.fetch(i.hash(), BlockCompanionClient::load);
    }

    private static String serverStatus(SyncClient s) {
        if (s == null || !s.serverPresent()) return Component.translatable("blockcompanion.shared.no_server").getString();
        Features f = s.features();
        if (!f.syncEnabled()) return Component.translatable("blockcompanion.shared.disabled").getString();
        String quota = f.playerQuota() < 0 ? "no quota" : size(f.playerUsed()) + " of " + size(f.playerQuota()) + " used";
        return s.serverSoftware() + " · " + quota + ", files up to " + size(f.maxFileSize());
    }

    // ---- right: the picked placement --------------------------------------------------------------------------------

    private void initRight() {
        int x = rx + 6, w = rw - 12;
        // Name, (place and turn), bar, count line.
        actionsY = top + 8 + 12 + (advanced ? 20 : 0) + 14 + 14;
        int y = actionsY;
        hereButton = Ui.button("Bring here", "Move it to just in front of you.", b -> {
            LoadedPlacement lp = shownPlacement();
            if (lp != null) BlockCompanionClient.bringHere(lp);
        });
        turnButton = Ui.button("Turn 90°", "Turns it a quarter clockwise.", b -> {
            LoadedPlacement lp = shownPlacement();
            if (lp == null || lp.locked(PlacementLock.ROTATION) || BlockCompanionClient.heldByOther(lp) != null) return;
            lp.placement.rotate(1);
            BlockCompanionClient.changed(lp);
        });
        mirrorButton = Ui.button("Mirror", "Mirrors it left to right.", b -> {
            LoadedPlacement lp = shownPlacement();
            if (lp == null || lp.locked(PlacementLock.MIRROR) || BlockCompanionClient.heldByOther(lp) != null) return;
            lp.placement.toggleMirror();
            BlockCompanionClient.changed(lp);
        });
        lockButton = Ui.button("Lock: Off", LOCK_TIP, b -> {
            LoadedPlacement lp = shownPlacement();
            if (lp == null) return;
            LockPreset p = LockPreset.of(lp.locks).next();
            lp.locks.clear();
            lp.locks.addAll(p.locks);
            BlockCompanionClient.changed(lp);
            updateButtons();
        });
        List<Button> actions = new ArrayList<>(List.of(hereButton, turnButton, mirrorButton, lockButton));
        int cols;
        if (advanced) {
            viewButton = Ui.button("View: All", "What it shows: everything, layers up to the current one, one layer, only this "
                    + "schematic, or hidden. Same as " + BlockCompanionClient.keyName("view") + " on its box.", b -> {
                LoadedPlacement lp = shownPlacement();
                if (lp != null) BlockCompanionClient.nextView(lp);
                updateButtons();
            });
            liveButton = Ui.button("Live: Off", "Follow BlockDesigner: reload this project when the app sends a new version.", b -> {
                LoadedPlacement lp = shownPlacement();
                if (lp == null) return;
                lp.live = !lp.live;
                BlockCompanionClient.changed(lp);
                updateButtons();
            });
            actions.add(viewButton);
            actions.add(liveButton);
            cols = 3;
        } else {
            cols = (w - 3 * Ui.GAP) / 4 >= 64 ? 4 : 2;
        }
        int bw = (w - (cols - 1) * Ui.GAP) / cols;
        for (int i = 0; i < actions.size(); i++) {
            Button b = actions.get(i);
            b.setX(x + (i % cols) * (bw + Ui.GAP));
            b.setY(y + (i / cols) * 24);
            b.setWidth(bw);
            placementButtons.add(addRenderableWidget(b));
        }
        y += ((actions.size() + cols - 1) / cols) * 24;

        int half = (w - Ui.GAP) / 2;
        if (advanced) {
            // The BlockDesigner link: a heading with its state, then Start link / Get project and Send now.
            linkY = y + 4;
            linkButton = addRenderableWidget(Ui.button("Get project", null, x, linkY + 14, half, b -> {
                if (ClientLink.state() == ClientLink.State.OFF) BlockCompanionClient.startLink();
                else BlockCompanionClient.grab();
                updateButtons();
            }));
            sendButton = addRenderableWidget(Ui.button("Send now", "Sends your placements, their progress and your linked chests to BlockDesigner now.",
                    x + half + Ui.GAP, linkY + 14, half, b -> {
                        if (ClientLink.sendStatus()) BlockCompanionClient.actionBar("Sent the build status to BlockDesigner");
                    }));
        }

        // The bottom: Edit in BlockDesigner (while it is connected), then Materials and AutoBuild.
        int by = bottom - 26;
        editButton = addRenderableWidget(Ui.button("Edit in BlockDesigner", "Opens it in BlockDesigner as the current project. It then "
                + "follows BlockDesigner: your changes there show up here live.", x, by - 24, w, b -> {
            LoadedPlacement lp = shownPlacement();
            if (lp != null) BlockCompanionClient.editInBlockDesigner(lp);
        }));
        materialsButton = addRenderableWidget(Ui.button("Materials (" + BlockCompanionClient.keyName("resources") + ")",
                "What it still needs, against what you carry and your linked chests.", x, by, half, b -> {
                    LoadedPlacement lp = shownPlacement();
                    if (lp != null) minecraft.setScreen(new ResourceScreen(this, lp));
                }));
        autoButton = addRenderableWidget(Ui.button("AutoBuild...", null, x + half + Ui.GAP, by, half, b -> {
            LoadedPlacement lp = shownPlacement();
            if (lp != null) minecraft.setScreen(new AutoBuildScreen(this, lp));
        }));
        int quarter = (half - Ui.GAP) / 2;
        pauseButton = addRenderableWidget(Ui.button("Pause", "Pause AutoBuild; Resume carries on where it stopped.", x + half + Ui.GAP, by, quarter,
                b -> {
                    LoadedPlacement lp = shownPlacement();
                    Message.AutoBuildStatus st = AutoBuildClient.status(lp);
                    boolean paused = st != null && st.state() == AutoBuildJob.State.PAUSED;
                    AutoBuildClient.control(lp, paused ? Message.AutoBuildAction.RESUME : Message.AutoBuildAction.PAUSE);
                }));
        stopButton = addRenderableWidget(Ui.button("Stop", "Stop AutoBuild. What it placed stays.", x + half + Ui.GAP + quarter + Ui.GAP, by,
                half - quarter - Ui.GAP, b -> AutoBuildClient.control(shownPlacement(), Message.AutoBuildAction.STOP)));
    }

    /** The placement the right side is about: the one picked in the list, else (on the server list) the active one. */
    private LoadedPlacement shownPlacement() {
        if (rows != null) return rows.selectedRow() instanceof LoadedPlacement lp ? lp : null;
        return BlockCompanionClient.active();
    }

    // ---- state ------------------------------------------------------------------------------------------------------

    private void updateButtons() {
        if (rows != null) {
            Object sel = rows.selectedRow();
            boolean file = sel instanceof SchematicLibrary.Entry;
            loadButton.visible = deleteButton.visible = file;
            unloadButton.visible = sel instanceof LoadedPlacement;
            folderButton.visible = !file;
            if (!unloadButton.visible) {
                folderButton.setX(lx + 6);
                folderButton.setWidth(lw - 12);
            } else {
                int half = (lw - 12 - Ui.GAP) / 2;
                folderButton.setX(lx + 6 + half + Ui.GAP);
                folderButton.setWidth(half);
            }
        }
        if (shareButton != null) {
            SyncClient s = sync();
            Features f = s == null ? Features.NONE : s.features();
            boolean on = s != null && s.serverPresent() && f.syncEnabled();
            boolean admin = f.can(Permission.ADMIN);
            Object selected = shared.selected();
            shareButton.active = on && BlockCompanionClient.placement() != null && (f.can(Permission.PLACE) || admin);
            sharedLoad.active = on && selected != null;
            sharedLock.active = on && selected instanceof SharedPlacement p && (admin || (p.owner().equals(s.self()) && f.can(Permission.LOCK)));
            sharedLock.setMessage(Component.literal(selected instanceof SharedPlacement p && p.locked() ? "Unlock" : "Lock"));
            sharedDelete.active = on && (selected instanceof SharedPlacement p ? !p.locked() || admin || p.owner().equals(s.self())
                    : selected instanceof SchematicInfo i && (admin || i.uploader().equals(s.self())));
            sharedUnlink.active = on && s.linked() != null;
        }
        if (hereButton == null) return;
        LoadedPlacement lp = shownPlacement();
        boolean any = lp != null;
        for (Button b : placementButtons) b.visible = any;
        materialsButton.visible = any;
        ClientLink.State link = ClientLink.state();
        editButton.visible = any && link == ClientLink.State.CONNECTED;
        if (linkButton != null) {
            linkButton.visible = sendButton.visible = any;
            linkButton.setMessage(Component.literal(link == ClientLink.State.OFF ? "Start link" : "Get project"));
            if (link != linkTipFor) {
                linkTipFor = link;
                linkButton.setTooltip(Tooltip.create(Component.literal(link == ClientLink.State.OFF
                        ? "Starts the link, so BlockDesigner's BlockCompanion Plugin can find this game."
                        : "Asks BlockDesigner for the project it has open; it arrives in front of you.")));
            }
            linkButton.active = link != ClientLink.State.WAITING;
            sendButton.active = link == ClientLink.State.CONNECTED;
        }
        updateAuto(lp);
        if (!any) return;
        LockPreset lock = LockPreset.of(lp.locks);
        lockButton.setMessage(Component.literal("Lock: ").append(Component.literal(lock.label).withColor(lock == LockPreset.NONE ? Ui.TEXT : Ui.INFO)));
        boolean held = BlockCompanionClient.heldByOther(lp) != null;
        hereButton.active = BlockCompanionClient.here(lp) && !held && !lp.locked(PlacementLock.POSITION);
        turnButton.active = !held && !lp.locked(PlacementLock.ROTATION);
        mirrorButton.active = !held && !lp.locked(PlacementLock.MIRROR);
        if (viewButton != null) {
            viewButton.setMessage(Component.literal("View: " + BlockCompanionClient.viewName(lp)));
            liveButton.setMessage(Component.literal("Live: ").append(Component.literal(lp.live ? "On" : "Off").withColor(lp.live ? Ui.GOOD : Ui.TEXT)));
            liveButton.active = lp.fromBlockDesigner();
        }
    }

    /** AutoBuild... or, while a build of it runs, Pause / Resume and Stop with a line over them. */
    private void updateAuto(LoadedPlacement lp) {
        Message.AutoBuildStatus st = lp == null ? null : AutoBuildClient.status(lp);
        boolean on = st != null && !st.state().over();
        autoButton.visible = lp != null && !on;
        pauseButton.visible = stopButton.visible = lp != null && on;
        autoLine = "";
        if (on) {
            boolean paused = st.state() == AutoBuildJob.State.PAUSED;
            pauseButton.setMessage(Component.literal(paused ? "Resume" : "Pause"));
            autoLine = Ui.fit(font, AutoBuildClient.line(st), rw - 12);
            autoLineColor = st.state() == AutoBuildJob.State.RUNNING ? Ui.ACCENT : Ui.WARN;
        } else if (st != null && st.state() == AutoBuildJob.State.FINISHED && !st.message().isEmpty()) {
            autoLine = Ui.fit(font, st.message(), rw - 12);
            autoLineColor = Ui.GOOD;
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (rows != null && rows.stale()) fillRows(null);
        updateButtons();
    }

    // ---- drawing ----------------------------------------------------------------------------------------------------

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Ui.panel(g, lx, top, lw, bottom - top);
        Ui.panel(g, rx, top, rw, bottom - top);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Ui.titleBar(g, font, title, null, width);
        if (server) drawShared(g);
        else if (error != null) Ui.text(g, font, Ui.fit(font, error, lw - 16), rows.getX() + 4, rows.getY() + 6, Ui.BAD);
        else if (rows.children().size() <= 1) {
            Ui.wrapped(g, font, Component.translatable("blockcompanion.library.empty"), rows.getX() + 6, rows.getY() + 20, rows.getWidth() - 12, Ui.MUTED, 4);
        }
        Object sel = rows != null ? rows.selectedRow() : null;
        LoadedPlacement lp = shownPlacement();
        if (lp != null) drawPlacement(g, lp);
        else if (sel instanceof SchematicLibrary.Entry e) drawFile(g, e);
        else {
            String msg = BlockCompanionClient.placements().isEmpty() ? "Nothing loaded. Pick a file on the left and press Load."
                    : "Pick something on the left.";
            Ui.wrapped(g, font, Component.literal(msg), rx + 6, top + 8, rw - 12, Ui.MUTED, 3);
        }
    }

    private void drawPlacement(GuiGraphics g, LoadedPlacement lp) {
        int x = rx + 6, w = rw - 12, y = top + 8;
        Ui.shadowed(g, font, Ui.fit(font, lp.shortName(), w), x, y, Ui.ACCENT);
        y += 12;
        if (advanced) {
            Ui.text(g, font, Ui.fit(font, dimension(lp.dimension), w), x, y, Ui.SOFT);
            y += 10;
            String turn = (lp.placement.rotation() != 0 ? "turned " + lp.placement.rotation() * 90 + "°" : "not turned")
                    + (lp.placement.mirrored() ? " · mirrored" : " · not mirrored");
            String where = lp.placement.origin().x() + ", " + lp.placement.origin().y() + ", " + lp.placement.origin().z() + " · " + turn;
            Ui.text(g, font, Ui.fit(font, where, w), x, y, Ui.MUTED);
            y += 10;
        }
        ProgressTracker t = lp.progress().tracker();
        y += 2;
        if (t != null) {
            ProgressTracker.Totals tot = t.totals();
            double f = tot.fraction();
            String pct = String.format(Locale.ROOT, "%.0f%%", Math.floor(f * 100));
            int bw = w - 28;
            if (f >= 1) Bars.solid(g, x, y + 2, bw, 1, 0xFFFFD75A);
            else Bars.gradient(g, x, y + 2, bw, f);
            Ui.rightText(g, font, pct, x + w, y, Ui.TEXT);
            y += 12;
            String line;
            if (tot.complete()) line = "Finished";
            else if (advanced) {
                int chests = BlockCompanionClient.config().countChests ? ChestTracker.get().chests().size() : 0;
                line = String.format(Locale.ROOT, "%,d of %,d placed · %,d left", tot.correct(), tot.total(), tot.left())
                        + (chests > 0 ? " · " + chests + (chests == 1 ? " linked chest" : " linked chests") : "");
            } else line = String.format(Locale.ROOT, "%,d %s left", tot.left(), tot.left() == 1 ? "block" : "blocks");
            Ui.text(g, font, Ui.fit(font, line, w), x, y, tot.complete() ? Ui.GOOD : Ui.MUTED);
        } else {
            Ui.text(g, font, "Counting...", x, y, Ui.MUTED);
        }
        if (linkButton != null && linkButton.visible) {
            Ui.section(g, font, "BlockDesigner", x, linkY, w);
            String state = switch (ClientLink.state()) {
                case OFF -> "Link off";
                case WAITING -> "Waiting";
                case CONNECTED -> {
                    List<GameLink.App> apps = ClientLink.connections();
                    yield apps.isEmpty() ? "Connected" : "Connected · " + apps.get(0).name()
                            + (apps.get(0).version().isEmpty() ? "" : " " + apps.get(0).version());
                }
            };
            state = Ui.fit(font, state, w - font.width("BlockDesigner") - 12);
            Ui.rightText(g, font, state, x + w, linkY, LinkPanel.stateColor());
        }
        if (!autoLine.isEmpty()) {
            int ly = (editButton.visible ? editButton.getY() : materialsButton.getY()) - 12;
            Ui.text(g, font, autoLine, x, ly, autoLineColor);
        }
    }

    private void drawFile(GuiGraphics g, SchematicLibrary.Entry e) {
        int x = rx + 6, w = rw - 12, y = top + 8;
        Ui.shadowed(g, font, Ui.fit(font, fileName(e.name()), w), x, y, Ui.ACCENT);
        y += 12;
        int copies = loadedFrom(e.name()).size();
        Ui.text(g, font, copies == 0 ? "Not loaded. Load puts it in front of you." : copies == 1 ? "Loaded in this world." : "Loaded " + copies + " times.",
                x, y, Ui.MUTED);
        y += 14;
        if (advanced) {
            Ui.text(g, font, Ui.fit(font, e.kind().label() + " · " + size(e.size()) + " · " + e.name(), w), x, y, Ui.SOFT);
            y += 12;
            String info = describe(e);
            if (info != null) Ui.wrapped(g, font, Component.literal(info), x, y, w, Ui.MUTED, 4);
        }
    }

    private void drawShared(GuiGraphics g) {
        SyncClient s = sync();
        if (s == null || !s.serverPresent()) {
            Ui.wrapped(g, font, Component.literal("Shared schematics need BlockCompanion on the server: the mod on a Fabric or NeoForge server, or the "
                    + "Paper plugin. Singleplayer uses This computer."), shared.getX() + 6, shared.getY() + 6, shared.getWidth() - 12, Ui.MUTED, 6);
        } else if (advanced) {
            Ui.text(g, font, Ui.fit(font, serverStatus(s), lw - 12), lx + 6, sharedLoad.getY() - 11, Ui.DIM);
        }
    }

    private static String dimension(String id) {
        String p = id.substring(id.indexOf(':') + 1).replace('_', ' ');
        return p.isEmpty() ? id : Character.toUpperCase(p.charAt(0)) + p.substring(1);
    }

    /** The file name without its folders. */
    private static String fileName(String name) {
        return name.substring(name.lastIndexOf('/') + 1);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** A line about a project: its layers. */
    private String describe(SchematicLibrary.Entry e) {
        if (!e.isProject()) return e.preferred() ? null : e.kind().label() + " file: loaded for compatibility, saves are .schem";
        String key;
        try {
            key = e.name() + "@" + Files.getLastModifiedTime(e.path()).toMillis();
        } catch (IOException ex) {
            key = e.name();
        }
        return projectInfo.computeIfAbsent(key, k -> {
            try {
                BdProject.Info info = BdProject.readInfo(e.path());
                StringBuilder b = new StringBuilder("Layers: ");
                int hidden = 0;
                for (int i = 0; i < info.layers().size(); i++) {
                    BdProject.LayerInfo l = info.layers().get(i);
                    if (i > 0) b.append(", ");
                    b.append(l.name());
                    if (!l.visible()) {
                        b.append(" (hidden)");
                        hidden++;
                    }
                }
                if (info.layers().isEmpty()) b.append("none");
                if (hidden > 0) b.append("; hidden layers are not placed");
                return b.toString();
            } catch (IOException | RuntimeException ex) {
                return "Can't read this project: " + ex.getMessage();
            }
        });
    }

    private static String size(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    /** Lists here draw no background of their own: the panel is behind them. */
    private abstract static class PanelList<E extends ObjectSelectionList.Entry<E>> extends ObjectSelectionList<E> {
        PanelList(Minecraft mc, int w, int h, int y, int rowHeight) {
            super(mc, w, h, y, rowHeight);
        }

        @Override
        public int getRowWidth() {
            return width - 18;
        }

        @Override
        protected int getScrollbarPosition() {
            return getX() + width - 7;
        }

        @Override
        protected void renderListBackground(GuiGraphics g) {
        }

        @Override
        protected void renderListSeparators(GuiGraphics g) {
        }
    }

    // ---- the list: in this world, then files ------------------------------------------------------------------------

    private final class Rows extends PanelList<Row> {
        /** The placements the list was filled with, to see when one is loaded or unloaded elsewhere (a key, the link). */
        private List<LoadedPlacement> filledWith = List.of();

        Rows(Minecraft mc, int w, int h, int y) {
            super(mc, w, h, y, 14);
        }

        Object selectedRow() {
            Row r = getSelected();
            return r == null ? null : r.value;
        }

        boolean stale() {
            return !filledWith.equals(BlockCompanionClient.placements());
        }

        void fill(List<LoadedPlacement> placements, List<SchematicLibrary.Entry> files, Object keep) {
            filledWith = List.copyOf(placements);
            clearEntries();
            Row pick = null;
            if (!placements.isEmpty() || advanced) {
                addEntry(new Row("In this world", null));
                for (LoadedPlacement lp : placements) {
                    Row r = new Row(lp, null);
                    addEntry(r);
                    if (lp == keep) pick = r;
                }
            }
            addEntry(new Row("Files", advanced ? Integer.toString(files.size()) : null));
            for (SchematicLibrary.Entry e : files) {
                Row r = new Row(e, null);
                addEntry(r);
                if (keep instanceof SchematicLibrary.Entry k && k.name().equals(e.name())) pick = r;
            }
            if (pick == null && keep instanceof LoadedPlacement) {
                // The kept placement went away: the active one, if any.
                for (Row r : children()) if (r.value == BlockCompanionClient.active() && r.value != null) pick = r;
            }
            super.setSelected(pick);
        }

        @Override
        public void setSelected(Row r) {
            super.setSelected(r);
            if (r != null && r.value instanceof LoadedPlacement lp) BlockCompanionClient.setActive(lp);
            updateButtons();
        }
    }

    private final class Row extends ObjectSelectionList.Entry<Row> {
        /** A heading (String), a placement or a file. */
        final Object value;
        /** A heading's right-hand note. */
        final String note;

        Row(Object value, String note) {
            this.value = value;
            this.note = note;
        }

        @Override
        public void render(GuiGraphics g, int index, int rowTop, int rowLeft, int rowWidth, int rowHeight, int mouseX, int mouseY, boolean hovering, float partialTick) {
            int top = rowTop, left = rowLeft, w = rowWidth, right = left + w - 2;
            if (value instanceof String header) {
                Ui.section(g, font, header, left + 2, top + 3, w - 4);
                if (note != null) Ui.rightText(g, font, note, right, top + 3, Ui.DIM);
            } else if (value instanceof LoadedPlacement lp) {
                ProgressTracker t = lp.progress().tracker();
                String pct = t == null ? "" : String.format(Locale.ROOT, "%.0f%%", Math.floor(t.totals().fraction() * 100));
                Ui.rightText(g, font, pct, right, top + 2, Ui.TEXT);
                int nameRight = right - font.width(pct) - 6;
                if (advanced) {
                    String where = lp.placement.origin().x() + ", " + lp.placement.origin().y() + ", " + lp.placement.origin().z();
                    if (font.width(where) < (nameRight - left) / 2) {
                        Ui.rightText(g, font, where, nameRight, top + 2, Ui.DIM);
                        nameRight -= font.width(where) + 6;
                    }
                }
                Ui.text(g, font, Ui.fit(font, lp.shortName(), nameRight - left - 4), left + 2, top + 2, lp.visible ? Ui.TEXT : Ui.MUTED);
            } else if (value instanceof SchematicLibrary.Entry e) {
                boolean loaded = !loadedFrom(e.name()).isEmpty();
                int nameRight = right;
                if (advanced) {
                    String info = e.kind().label() + "  " + size(e.size());
                    Ui.rightText(g, font, info, right, top + 2, Ui.DIM);
                    nameRight -= font.width(info) + 6;
                    String folder = e.name().contains("/") ? e.name().substring(0, e.name().lastIndexOf('/') + 1) : "";
                    String name = fileName(e.name());
                    int fx = left + 2;
                    if (!folder.isEmpty() && font.width(folder) < (nameRight - left) / 2) {
                        Ui.text(g, font, folder, fx, top + 2, Ui.DIM);
                        fx += font.width(folder);
                    }
                    Ui.text(g, font, Ui.fit(font, name, nameRight - fx - 4), fx, top + 2, loaded ? Ui.DIM : Ui.TEXT);
                } else {
                    Ui.text(g, font, Ui.fit(font, fileName(e.name()), nameRight - left - 4), left + 2, top + 2, loaded ? Ui.DIM : Ui.TEXT);
                }
                if (hovering && advanced) {
                    String info = describe(e);
                    if (info != null) Ui.tooltip(g, font, Component.literal(info), mouseX, mouseY);
                }
            }
        }

        private long lastClick;


        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {

            long now = Util.getMillis();

            boolean doubleClick = now - lastClick < 300;

            lastClick = now;
            if (value instanceof String) return false;
            rows.setSelected(this);
            if (doubleClick && value instanceof SchematicLibrary.Entry) loadSelected();
            return true;
        }

        @Override
        public Component getNarration() {
            return Component.literal(value instanceof LoadedPlacement lp ? lp.shortName()
                    : value instanceof SchematicLibrary.Entry e ? e.name() : Objects.toString(value));
        }
    }

    // ---- the shared list --------------------------------------------------------------------------------------------

    private final class SharedList extends PanelList<SharedEntry> {
        SharedList(Minecraft mc, int w, int h, int y) {
            super(mc, w, h, y, 14);
        }

        Object selected() {
            SharedEntry e = getSelected();
            return e == null ? null : e.row;
        }

        void rebuild() {
            Object keep = selected();
            clearEntries();
            SyncClient s = sync();
            if (s == null || !s.serverPresent() || !s.features().syncEnabled()) return;
            List<SharedPlacement> placements = new ArrayList<>(s.placements());
            placements.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
            addEntry(new SharedEntry("Placements"));
            for (SharedPlacement p : placements) addEntry(new SharedEntry(p));
            addEntry(new SharedEntry("Schematics"));
            for (SchematicInfo i : s.schematics()) addEntry(new SharedEntry(i));
            // Keep the selection if it still exists (by id or hash, since records are replaced on every update).
            for (SharedEntry e : children()) {
                if (e.row instanceof SharedPlacement p && keep instanceof SharedPlacement q && p.id().equals(q.id())) super.setSelected(e);
                if (e.row instanceof SchematicInfo i && keep instanceof SchematicInfo j && i.hash().equals(j.hash())) super.setSelected(e);
            }
        }

        @Override
        public void setSelected(SharedEntry e) {
            super.setSelected(e);
            updateButtons();
        }
    }

    private final class SharedEntry extends ObjectSelectionList.Entry<SharedEntry> {
        /** A heading (String), a placement or a schematic. */
        final Object row;

        SharedEntry(Object row) {
            this.row = row;
        }

        @Override
        public void render(GuiGraphics g, int index, int rowTop, int rowLeft, int rowWidth, int rowHeight, int mouseX, int mouseY, boolean hovering, float partialTick) {
            int top = rowTop, left = rowLeft, w = rowWidth, right = left + w - 2;
            SyncClient s = sync();
            if (row instanceof String header) {
                Ui.section(g, font, header, left + 2, top + 3, w - 4);
            } else if (row instanceof SharedPlacement p) {
                String state = p.editor() != null ? p.editorName() + " moving" : p.locked() ? "locked" : "";
                String info = advanced ? p.ownerName() + "  " + p.x() + " " + p.y() + " " + p.z() + (state.isEmpty() ? "" : "  [" + state + "]") : state;
                boolean linked = s != null && p.id().equals(s.linked());
                int color = linked ? Ui.ACCENT : p.locked() ? 0xFFFFB070 : Ui.TEXT;
                Ui.text(g, font, Ui.fit(font, p.name(), w - font.width(info) - 12), left + 2, top + 2, color);
                Ui.rightText(g, font, info, right, top + 2, Ui.MUTED);
            } else if (row instanceof SchematicInfo i) {
                String info = advanced ? i.uploaderName() + "  " + size(i.size()) : i.uploaderName();
                Ui.text(g, font, Ui.fit(font, i.name(), w - font.width(info) - 12), left + 2, top + 2, Ui.TEXT);
                Ui.rightText(g, font, info, right, top + 2, Ui.MUTED);
            }
        }

        private long lastClick;


        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {

            long now = Util.getMillis();

            boolean doubleClick = now - lastClick < 300;

            lastClick = now;
            if (row instanceof String) return false;
            shared.setSelected(this);
            if (doubleClick) loadShared();
            return true;
        }

        @Override
        public Component getNarration() {
            return Component.literal(Objects.toString(row));
        }
    }
}

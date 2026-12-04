package io.blockcompanion.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import io.blockcompanion.client.BlockCompanionClient;
import io.blockcompanion.client.ClientConfig;
import io.blockcompanion.client.Keys;
import io.blockcompanion.core.hud.Palette;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Every BlockCompanion setting. Three pages as tabs along the top: Basics (the common switches in two columns, names
 * only, the description as a tooltip), Keys and, in Advanced mode, More: every section (ghost look, colours, building
 * and the stick, on screen, effects, AutoBuild defaults, the BlockDesigner link), each opened as one scrolling column
 * of rows with a short description under each option. A change applies at once and is saved. The Keys page rebinds
 * BlockCompanion's keys right here (click, then press a key; Esc clears); Simple mode lists the six used while building.
 */
public final class SettingsScreen extends Screen {
    private static final List<String> TOOLS = List.of("minecraft:stick", "minecraft:blaze_rod", "minecraft:bone", "minecraft:feather",
            "minecraft:wooden_axe", "");
    private static final int FOOTER_H = 30, ROW_H = 22;

    /** The pages along the top. */
    public enum Page {
        BASICS("Basics"), KEYS("Keys"), MORE("More");

        final String label;

        Page(String label) {
            this.label = label;
        }

        static Page parse(String s) {
            for (Page p : values()) if (p.name().equalsIgnoreCase(s)) return p;
            return BASICS;
        }
    }

    /** The sections the More page opens, in order. */
    public enum Tab {
        GHOSTS("Ghost look", "How missing blocks look", "Opacity, shimmer, draw distance, interact range, real shapes"),
        COLORS("Every colour", "Ghost, mark and box colours", "Presets, and each ghost, mark and box colour"),
        BUILDING("Building and the stick", "Placing blocks and moving schematics", "Easy and auto place, the stick, the keys held with it, linked chests"),
        HUD("On screen", "What shows on screen while building", "Info panel, crosshair hint, tool panel, HUD layout"),
        EFFECTS("Effects, one by one", "Sparkles, sounds and celebrations", "Sparkles, sounds, layer done, next layer, build finished"),
        AUTOBUILD("AutoBuild defaults", "The server builds from your linked chests: the defaults for each build", "Speed, blocks in the way, order and the rest"),
        LINK("BlockDesigner link", "The live link to BlockDesigner", "Start and stop the link, start with the game, progress file"),
        KEYS("Keys", "BlockCompanion's key bindings", "Every key");

        final String label, blurb, summary;

        Tab(String label, String blurb, String summary) {
            this.label = label;
            this.blurb = blurb;
            this.summary = summary;
        }
    }

    /** One Basics setting: its name, what it does (the tooltip), its control, and whether only Advanced shows it. */
    private record Basic(String name, String description, AbstractWidget control, boolean advanced) {
    }

    private final Screen lastScreen;
    private Page page;
    /** The section open from the More page, or null on the pages. */
    private final Tab tab;
    private boolean advanced;
    private OptionList list;
    private Button resetButton;
    private boolean resetArmed;
    /** The key waiting for a new binding, or null. */
    private KeyMapping selectedKey;
    private int panelX, panelY, panelW, panelH;
    /** Basics in two columns: the headings and rows to draw, and where the columns are. */
    private final List<Object[]> labels = new ArrayList<>();

    public SettingsScreen(Screen parent) {
        this(parent, Page.parse(BlockCompanionClient.config().settingsTab));
    }

    public SettingsScreen(Screen parent, Page page) {
        super(Component.literal("BlockCompanion settings"));
        this.lastScreen = parent;
        this.page = page;
        this.tab = null;
    }

    /** One section on its own, as the More page opens it. */
    public SettingsScreen(Screen parent, Tab tab) {
        super(Component.literal("BlockCompanion settings"));
        this.lastScreen = parent;
        this.page = Page.MORE;
        this.tab = tab;
    }

    /** A fresh copy of this screen on the same page or section, showing current values (after the colour editor). */
    Screen reopen() {
        return tab != null ? new SettingsScreen(lastScreen, tab) : new SettingsScreen(lastScreen, page);
    }

    private static ClientConfig config() {
        return BlockCompanionClient.config();
    }

    private static void changed() {
        BlockCompanionClient.configChanged();
    }

    private void open(Screen screen) {
        minecraft.gui.setScreen(screen);
    }

    // ---- layout -----------------------------------------------------------------------------------------------------

    @Override
    protected void init() {
        advanced = config().advanced;
        if (page == Page.MORE && !advanced && tab == null) page = Page.BASICS;
        labels.clear();
        list = null;
        int top = Ui.TITLE_H + Ui.PAD, bottom = height - FOOTER_H;
        int m = Math.max(8, Math.min(24, width * 3 / 100));
        panelW = Math.min(width - 2 * m, tab != null || page != Page.BASICS ? 460 : 560);
        panelX = (width - panelW) / 2;
        int by = height - FOOTER_H + 5;

        if (tab != null) {
            // One section, from the More page.
            panelY = top;
            panelH = bottom - panelY - 2;
            list = new OptionList(minecraft, panelX + 3, panelY + 3, panelW - 6, panelH - 6);
            addRenderableWidget(list);
            fill(list);
            int bw = Math.min(100, (width - 2 * Ui.PAD - 2 * Ui.GAP) / 3);
            addRenderableWidget(Ui.button("< Back", "Back to the More page.", Ui.PAD, by, bw, b -> open(new SettingsScreen(lastScreen, Page.MORE))));
            resetButton = addRenderableWidget(Ui.button("Reset section", "Puts everything in this section back to its default.",
                    width - Ui.PAD - 2 * bw - Ui.GAP, by, bw, b -> reset()));
            addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(width - Ui.PAD - bw, by, bw, 20).build());
            resetArmed = false;
            return;
        }

        // The page tabs.
        List<Page> pages = advanced ? List.of(Page.values()) : List.of(Page.BASICS, Page.KEYS);
        int tw = Math.min(90, (width - 2 * Ui.PAD) / pages.size()), tx = (width - pages.size() * tw) / 2;
        for (int i = 0; i < pages.size(); i++) {
            Page p = pages.get(i);
            MutableComponent label = Component.literal(p.label);
            if (p == page) label = label.withColor(Ui.ACCENT);
            Button b = addRenderableWidget(Button.builder(label, x -> selectPage(p)).bounds(tx + i * tw, top - 1, tw, 20).build());
            b.active = p != page;
        }
        panelY = top + 24;
        panelH = bottom - panelY - 2;

        switch (page) {
            case BASICS -> initBasics();
            case KEYS -> {
                if (!advanced) fit(buildingKeys().size() + 1, 18);
                list = new OptionList(minecraft, panelX + 3, panelY + 3, panelW - 6, panelH - 6 - (advanced ? 0 : noteRoom));
                addRenderableWidget(list);
                addKeys(list, !advanced);
            }
            case MORE -> {
                fit(Tab.values().length - 1, 18);
                list = new OptionList(minecraft, panelX + 3, panelY + 3, panelW - 6, panelH - 6 - noteRoom);
                addRenderableWidget(list);
                for (Tab t : Tab.values()) {
                    if (t == Tab.KEYS) continue;
                    list.option(t.label, t.summary, Ui.button("Open...", t.blurb, b -> open(new SettingsScreen(lastScreen, t))));
                }
            }
        }

        // The footer: the guide and the mode on the left, reset all and done on the right.
        int bw = Math.min(80, (width - 2 * Ui.PAD - 3 * Ui.GAP) / 4);
        addRenderableWidget(Ui.button("Guide", "A short walk through BlockCompanion, a page at a time.", Ui.PAD, by, Math.min(60, bw),
                b -> open(new GuideScreen(this))));
        addRenderableWidget(LibraryScreen.modeButton(Ui.PAD + Math.min(60, bw) + Ui.GAP, by, Math.min(110, bw + 30), this::rebuildWidgets));
        resetButton = addRenderableWidget(Ui.button("Reset all", "Puts every BlockCompanion setting and key back to its default.",
                width - Ui.PAD - 2 * bw - Ui.GAP, by, bw, b -> reset()));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(width - Ui.PAD - bw, by, bw, 20).build());
        resetArmed = false;
    }

    /** The Basics page: two columns of headed rows (one scrolling column when the screen is narrow). */
    private void initBasics() {
        ClientConfig c = config();
        List<Object> left = new ArrayList<>(), right = new ArrayList<>();
        left.add("Ghosts");
        left.add(new Basic("Opacity", "How solid missing blocks look.",
                Ui.slider(0.3, 1, 0.05, c.ghostAlpha, v -> Math.round(v * 100) + "%", v -> c.ghostAlpha = (float) v, null), false));
        left.add(new Basic("Draw distance", "Ghosts further away than this aren't drawn, which keeps big schematics smooth. Progress is still counted everywhere.",
                Ui.slider(0, 256, 16, c.ghostDistance, v -> v < 1 ? "Unlimited" : Math.round(v) + " blocks", v -> c.ghostDistance = (int) Math.round(v), null), false));
        List<String> presets = new ArrayList<>();
        for (Palette.Preset preset : Palette.PRESETS) presets.add(preset.name());
        Palette.Preset now = c.colors.matchingPreset();
        String current = now == null ? "Custom" : now.name();
        if (now == null) presets.add(current);
        left.add(new Basic("Colour set", "Every ghost, mark and box colour at once. Colour-blind safe uses purple and blue for wrong blocks. "
                + "Each colour on its own: More, Every colour.", Ui.cycle(presets, current, v -> v, v -> {
                    for (Palette.Preset preset : Palette.PRESETS) if (preset.name().equals(v)) c.colors.apply(preset);
                }, null), true));
        left.add("Building");
        left.add(new Basic("Easy place (" + Keys.EASY_PLACE.getTranslatedKeyMessage().getString() + ")",
                "Right-click a ghost with its block to place exactly that block there. The key switches it too.",
                Ui.toggle(c.easyPlace, v -> c.easyPlace = v, null), false));
        left.add(new Basic("Auto place", "Missing blocks within reach place themselves, bottom layer first, from the blocks you carry. "
                + "Pauses in menus, in spectator and while you hold something that isn't a block.", Ui.toggle(c.easyPlaceAuto, v -> c.easyPlaceAuto = v, null), false));
        left.add(new Basic("Material helper", "Holding a block marks the nearest ghosts that need it.",
                Ui.toggle(c.materialHelper, v -> c.materialHelper = v, null), true));
        left.add(new Basic("Count linked chests", "What your linked chests hold counts in Materials, the info panel and the BlockCompanion Plugin.",
                Ui.toggle(c.countChests, v -> c.countChests = v, null), true));
        right.add("On screen");
        right.add(new Basic("Info panel", "The schematic and its progress, while one is loaded.", Ui.toggle(c.progressHud, v -> c.progressHud = v, null), false));
        right.add(new Basic("Tool panel", "With the stick in hand: what it does on what you look at.", Ui.toggle(c.toolHud, v -> c.toolHud = v, null), true));
        right.add(new Basic("Crosshair hint", "Small text left of the crosshair: what a wrong block should be.",
                Ui.toggle(c.crosshairHint, v -> c.crosshairHint = v, null), true));
        right.add(new Basic("HUD layout", "Drag the HUD pieces where you want them and set their size.",
                Ui.button("Move pieces...", null, b -> open(new HudEditorScreen(this))), false));
        right.add("Effects");
        right.add(new Basic("Sparkles and sounds", "A few particles when a ghost is filled correctly, a low note for a wrong block.",
                Ui.toggle(c.particles || c.sounds, v -> c.particles = c.sounds = v, null), false));
        right.add(new Basic("Celebrations", "A toast when a layer is done, fireworks when the whole build is.",
                Ui.toggle(c.layerCelebration || c.finishCelebration, v -> c.layerCelebration = c.finishCelebration = v, null), true));

        int gap = 12, cw = (panelW - 16 - gap) / 2;
        if (cw < 150 || Math.max(columnHeight(left), columnHeight(right)) + 6 > panelH) {
            // Narrow or short (a big GUI scale): one scrolling column of the same rows.
            list = new OptionList(minecraft, panelX + 3, panelY + 3, panelW - 6, panelH - 6);
            addRenderableWidget(list);
            List<Object> all = new ArrayList<>(left);
            all.addAll(right);
            for (Object o : all) {
                if (o instanceof String h) list.header(h);
                else if (o instanceof Basic bs && (advanced || !bs.advanced())) list.option(bs.name(), bs.description(), bs.control());
            }
            return;
        }
        int end = Math.max(layColumn(left, panelX + 8, cw), layColumn(right, panelX + 8 + cw + gap, cw));
        panelH = Math.min(panelH, end + 6 - panelY);
    }

    /** Shrinks the panel to {@code rows} rows plus {@code extra} pixels, when that is less than the room there is. */
    private void fit(int rows, int extra) {
        int want = rows * OptionList.ROW + 8 + extra;
        // Too tall for the screen: the list scrolls, and keeps the note's line free below it.
        noteRoom = want > panelH ? extra : 0;
        panelH = Math.min(panelH, want);
    }

    /** Height kept free under a scrolling list for the page's note line (0 when the rows fit). */
    private int noteRoom;

    /** How tall a Basics column would be, from the panel's top, laid out by {@link #layColumn}. */
    private int columnHeight(List<Object> items) {
        int y = 8;
        for (Object o : items) {
            if (o instanceof String) {
                if (y > 8) y += 4;
                y += 14;
            } else if (o instanceof Basic bs && (advanced || !bs.advanced())) {
                y += ROW_H;
            }
        }
        return y;
    }

    /** Lays out a Basics column; returns where it ends. */
    private int layColumn(List<Object> items, int x, int w) {
        int y = panelY + 8, controlW = Math.min(110, w * 45 / 100);
        for (Object o : items) {
            if (o instanceof String h) {
                if (y > panelY + 8) y += 4;
                labels.add(new Object[]{h, x, y, w, true});
                y += 14;
            } else if (o instanceof Basic bs && (advanced || !bs.advanced())) {
                AbstractWidget c = bs.control();
                c.setX(x + w - controlW);
                c.setY(y);
                c.setWidth(controlW);
                c.setTooltip(Tooltip.create(Component.literal(bs.description())));
                addRenderableWidget(c);
                labels.add(new Object[]{Ui.fit(font, bs.name(), w - controlW - 6), x, y + 6, w, false});
                y += ROW_H;
            }
        }
        return y;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.panel(g, panelX, panelY, panelW, panelH);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        Ui.titleBar(g, font, tab != null ? Component.literal("BlockCompanion settings: " + tab.label) : title, tab != null ? tab.blurb : null, width);
        for (Object[] l : labels) {
            if ((boolean) l[4]) Ui.section(g, font, (String) l[0], (int) l[1], (int) l[2], (int) l[3]);
            else Ui.text(g, font, (String) l[0], (int) l[1], (int) l[2], Ui.TEXT);
        }
        if (page == Page.KEYS && tab == null && !advanced) {
            Ui.centered(g, font, Ui.fit(font, "Every other key: switch to Advanced, or Options > Controls.", panelW - 12), width / 2,
                    panelY + panelH - 14, Ui.DIM);
        }
        if (page == Page.MORE && tab == null) {
            Ui.centered(g, font, "Updates are manual: the mod never goes online.", width / 2, panelY + panelH - 14, Ui.DIM);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (list != null) list.tick();
    }

    private void selectPage(Page p) {
        if (p == page) return;
        page = p;
        selectedKey = null;
        config().settingsTab = p.name();
        changed();
        rebuildWidgets();
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(lastScreen);
    }

    // ---- reset ------------------------------------------------------------------------------------------------------

    private void reset() {
        if (!resetArmed) {
            resetArmed = true;
            resetButton.setMessage(Component.literal("Click again").withColor(Ui.BAD));
            return;
        }
        if (tab != null) reset(tab);
        else for (Tab t : Tab.values()) reset(t);
        changed();
        rebuildWidgets();
    }

    private void reset(Tab t) {
        ClientConfig c = config(), d = new ClientConfig();
        switch (t) {
            case GHOSTS -> {
                c.ghostAlpha = d.ghostAlpha;
                c.ghostShimmer = d.ghostShimmer;
                c.ghostDistance = d.ghostDistance;
                c.interactRange = d.interactRange;
                c.ghostBlockEntities = d.ghostBlockEntities;
            }
            case BUILDING -> {
                c.easyPlace = d.easyPlace;
                c.easyPlaceAutoPick = d.easyPlaceAutoPick;
                c.easyPlaceAuto = d.easyPlaceAuto;
                c.easyPlaceAutoRate = d.easyPlaceAutoRate;
                c.pickGhost = d.pickGhost;
                c.materialHelper = d.materialHelper;
                c.materialHelperCells = d.materialHelperCells;
                c.reach = d.reach;
                c.toolItem = d.toolItem;
                c.boxesAlways = d.boxesAlways;
                c.toolRequired = d.toolRequired;
                c.toolMode = d.toolMode;
                c.moveModifier = d.moveModifier;
                c.rotateModifier = d.rotateModifier;
                c.linkModifier = d.linkModifier;
                c.clearModifier = d.clearModifier;
                c.cornerModifier = d.cornerModifier;
                c.countChests = d.countChests;
                c.restockCount = d.restockCount;
            }
            case AUTOBUILD -> c.setAutoBuildDefaults(d.autoBuildDefaults(), d.autoBuildOnlyHeld);
            case HUD -> {
                c.progressHud = d.progressHud;
                c.crosshairHint = d.crosshairHint;
                c.toolHud = d.toolHud;
            }
            case EFFECTS -> {
                c.particles = d.particles;
                c.sounds = d.sounds;
                c.layerCelebration = d.layerCelebration;
                c.autoAdvanceLayer = d.autoAdvanceLayer;
                c.finishCelebration = d.finishCelebration;
            }
            case COLORS -> c.colors.apply(Palette.DEFAULT);
            case KEYS -> {
                for (KeyMapping k : keys()) k.setKey(k.getDefaultKey());
                KeyMapping.resetMapping();
                minecraft.options.save();
            }
            case LINK -> {
                c.link = d.link;
                c.progressFile = d.progressFile;
            }
        }
    }

    // ---- sections ---------------------------------------------------------------------------------------------------

    private void fill(OptionList l) {
        ClientConfig c = config();
        switch (tab) {
            case GHOSTS -> {
                l.header("Look");
                l.option("Ghost opacity", "How solid missing blocks look.",
                        Ui.slider(0.3, 1, 0.05, c.ghostAlpha, v -> Math.round(v * 100) + "%", v -> c.ghostAlpha = (float) v, null));
                l.option("Shimmer", "A slight tint and a slow pulse that mark ghosts as not built yet.",
                        Ui.toggle(c.ghostShimmer, v -> c.ghostShimmer = v, null));
                l.option("Ghost distance", "Ghosts further away than this aren't drawn, which keeps big schematics smooth. Progress is still counted everywhere.",
                        Ui.slider(0, 256, 16, c.ghostDistance, v -> v < 1 ? "Unlimited" : Math.round(v) + " blocks", v -> c.ghostDistance = (int) Math.round(v), null));
                l.option("Interact range", "Comparing, auto place, easy place and the material helper only act on blocks this close to you. Ghosts are still drawn out to the ghost distance.",
                        Ui.slider(0, 256, 16, c.interactRange, v -> v < 1 ? "Unlimited" : Math.round(v) + " blocks", v -> c.interactRange = (int) Math.round(v), null));
                l.option("Real shapes", "Chests, signs, beds, banners and heads drawn with their real shapes.",
                        Ui.toggle(c.ghostBlockEntities, v -> c.ghostBlockEntities = v, null));
                l.option("Ghost colours", "The tint, wrong and in-the-way colours are in Every colour.",
                        Ui.button("Colours...", null, b -> open(new SettingsScreen(lastScreen, Tab.COLORS))));
            }
            case BUILDING -> {
                l.header("Placing blocks");
                l.option("Easy place", "Right-click a ghost with its block to place exactly that block there.",
                        Ui.toggle(c.easyPlace, v -> c.easyPlace = v, null));
                l.option("Block to hand", "Easy place takes the ghost's block from your inventory when you don't hold it.",
                        Ui.toggle(c.easyPlaceAutoPick, v -> c.easyPlaceAutoPick = v, null));
                l.option("Auto place", "Missing blocks within reach place themselves, bottom layer first, from the blocks you carry. "
                                + "Pauses in menus, in spectator and while you hold something that isn't a block. Has its own key.",
                        Ui.toggle(c.easyPlaceAuto, v -> c.easyPlaceAuto = v, null));
                l.option("Auto place speed", "Blocks a second at most. Keep it low on servers with anti-cheat.",
                        Ui.cycle(List.of(1, 2, 4, 6, 10, 20), c.easyPlaceAutoRate, n -> n + " a second", v -> c.easyPlaceAutoRate = v, null));
                l.option("Pick ghosts", "Middle click on a ghost picks its block.", Ui.toggle(c.pickGhost, v -> c.pickGhost = v, null));
                l.option("Material helper", "Holding a block marks the nearest ghosts that need it.",
                        Ui.toggle(c.materialHelper, v -> c.materialHelper = v, null));
                l.option("Helper marks", "How many ghosts the material helper marks at most.",
                        Ui.slider(8, 256, 8, c.materialHelperCells, v -> Integer.toString((int) v), v -> c.materialHelperCells = (int) v, null));

                l.header("Moving the schematic");
                // Both scroll modifiers held together switch the mode; that row follows them.
                Button switchMode = fixed(switchLabel(c));
                l.option("Move the box you look at (or the selection)", "Does the tool's mode: moves it, or mirrors it in Mirror mode. The selection only moves.",
                        modifier(c.moveModifier, "+scroll", v -> {
                            c.moveModifier = v;
                            switchMode.setMessage(Component.literal(switchLabel(c)));
                        }));
                l.option("Turn it 90°", "Turns the schematic you look at, whatever the mode.",
                        modifier(c.rotateModifier, "+scroll", v -> {
                            c.rotateModifier = v;
                            switchMode.setMessage(Component.literal(switchLabel(c)));
                        }));
                l.option("Switch between Move and Mirror", "Both keys above held together, with the tool in hand. The tool panel shows the mode.", switchMode);
                l.option("Tool mode", "What the move key + scroll does while looking at a box: move it or mirror it.",
                        Ui.cycle(List.of(io.blockcompanion.core.placement.ToolMode.values()), c.toolMode, m -> m.label, v -> c.toolMode = v, null));
                l.option("Cycle views", "Everything, layers up to here, this layer only, only this schematic, hidden. The key is in the Keys section.",
                        Ui.button(BlockCompanionClient.keyName("view"), "Change it on the Keys page.", b -> open(new SettingsScreen(lastScreen, Page.KEYS))));
                l.option("Only with the tool", "Moving, turning and mirroring (scroll and the mirror key) only work with the selection tool in hand.",
                        Ui.toggle(c.toolRequired, v -> c.toolRequired = v, null));
                l.option("Reach", "How far away looking at a box still counts.",
                        Ui.slider(16, 256, 8, c.reach, v -> (int) v + " blocks", v -> c.reach = v, null));
                l.option("Keys", "Every BlockCompanion key can be changed on the Keys page.", Ui.button("Keys...", null, b -> open(new SettingsScreen(lastScreen, Page.KEYS))));

                l.header("Selection tool and chests");
                l.option("Selection tool", "The item that marks corners, clears the selection and links chests.",
                        Ui.cycle(TOOLS, c.toolItem, SettingsScreen::toolName, v -> c.toolItem = v, null));
                l.option("Corners", "Hold this and left-click a block with the tool for corner 1, right-click for corner 2. Off: only the Mark corner key sets them.",
                        modifier(c.cornerModifier, "+left/right-click", v -> c.cornerModifier = v));
                l.option("Clear the selection", "Hold this and right-click with the tool, aimed at a block or not.",
                        modifier(c.clearModifier, "+right-click", v -> c.clearModifier = v));
                l.option("Link a chest", "Hold this and right-click a chest with the tool to link it; again to unlink it.",
                        modifier(c.linkModifier, "+right-click", v -> c.linkModifier = v));
                l.option("Show boxes", "When the selection and the schematic boxes show: only while the selection tool is in your hand, or always. Ghosts always show.",
                        Ui.cycle(List.of(false, true), c.boxesAlways, v -> v ? "Always" : "Only with tool", v -> c.boxesAlways = v, null));
                l.option("Count linked chests", "What your linked chests hold counts in Materials, the info panel and the BlockCompanion Plugin.",
                        Ui.toggle(c.countChests, v -> c.countChests = v, null));
                l.option("Fetch from chests", "How many easy place asks for at once from your linked chests (BlockCompanion servers).",
                        Ui.cycle(List.of(16, 32, 64, 128, 256, 576), c.restockCount, n -> n == 576 ? "9 stacks" : n + "", v -> c.restockCount = v, null));
                l.option("AutoBuild", "Its speed, order and the rest are in AutoBuild defaults.",
                        Ui.button("AutoBuild...", null, b -> open(new SettingsScreen(lastScreen, Tab.AUTOBUILD))));
            }
            case AUTOBUILD -> {
                // Started from the AutoBuild dialog of the B screen; its options change one build without touching these.
                io.blockcompanion.core.sync.SyncClient sync = io.blockcompanion.network.ClientSync.client();
                io.blockcompanion.core.sync.Features server = sync == null || !sync.serverPresent() ? null : sync.features();
                AutoBuildRows.fill(l, c.autoBuildDefaults(), c.autoBuildOnlyHeld, server, (o, held) -> {
                    c.setAutoBuildDefaults(o, held);
                    changed();
                });
            }
            case HUD -> {
                l.header("On screen");
                l.option("Info panel", "The schematic, its progress, the layer and the held block.",
                        Ui.toggle(c.progressHud, v -> c.progressHud = v, null));
                l.option("Crosshair hint", "Small text left of the crosshair: what a wrong block should be.",
                        Ui.toggle(c.crosshairHint, v -> c.crosshairHint = v, null));
                l.option("Tool panel", "While the selection tool is in your hand: its mode, what that does and its controls.",
                        Ui.toggle(c.toolHud, v -> c.toolHud = v, null));
                l.option("Layout", "Drag the HUD pieces where you want them and set their size.",
                        Ui.button("Edit HUD...", null, b -> open(new HudEditorScreen(this))));
            }
            case EFFECTS -> {
                l.header("While building");
                l.option("Sparkles", "A few particles when a ghost is filled correctly.", Ui.toggle(c.particles, v -> c.particles = v, null));
                l.option("Sounds", "A low note when you place a wrong block. It follows the Blocks volume.",
                        Ui.toggle(c.sounds, v -> c.sounds = v, null));
                l.header("Milestones");
                l.option("Layer done", "A toast and sparkles when a layer is finished.",
                        Ui.toggle(c.layerCelebration, v -> c.layerCelebration = v, null));
                l.option("Next layer when done", "In layer view, step to the next layer when the current one is finished.",
                        Ui.toggle(c.autoAdvanceLayer, v -> c.autoAdvanceLayer = v, null));
                l.option("Build finished", "Fireworks and a summary when the whole build is done.",
                        Ui.toggle(c.finishCelebration, v -> c.finishCelebration = v, null));
            }
            case COLORS -> addColors(l, c);
            case KEYS -> addKeys(l, false);
            case LINK -> LinkPanel.add(l);
        }
    }

    /** A modifier choice shown as it is used, "Shift+scroll"; "Off" switches that action off. */
    private static CycleButton<ClientConfig.Modifier> modifier(ClientConfig.Modifier value, String suffix, java.util.function.Consumer<ClientConfig.Modifier> set) {
        return Ui.cycle(List.of(ClientConfig.Modifier.values()), value, m -> m == ClientConfig.Modifier.NONE ? "Off" : m.label() + suffix, set, null);
    }

    /** "Ctrl+Shift+scroll": the turn and move modifiers together, or "Off" when either is off or they are the same. */
    private static String switchLabel(ClientConfig c) {
        ClientConfig.Modifier move = c.moveModifier, turn = c.rotateModifier;
        if (move == ClientConfig.Modifier.NONE || turn == ClientConfig.Modifier.NONE || move == turn) return "Off";
        return turn.label() + "+" + move.label() + "+scroll";
    }

    /** A control that can't be changed, showing {@code text}: for a key that follows other settings. */
    private static Button fixed(String text) {
        Button b = Button.builder(Component.literal(text), x -> {
        }).tooltip(Tooltip.create(Component.literal("Follows the two keys above."))).size(100, 20).build();
        b.active = false;
        return b;
    }

    private void addColors(OptionList l, ClientConfig c) {
        Palette p = c.colors;
        l.header("Preset");
        List<String> names = new ArrayList<>();
        for (Palette.Preset preset : Palette.PRESETS) names.add(preset.name());
        Palette.Preset now = p.matchingPreset();
        String current = now == null ? "Custom" : now.name();
        if (now == null) names.add(current);
        l.status(() -> swatchRow(p), () -> "Sets every colour at once. Colour-blind safe uses purple and blue for wrong blocks.", () -> 0,
                Ui.cycle(names, current, s -> s, v -> {
                    for (Palette.Preset preset : Palette.PRESETS) if (preset.name().equals(v)) p.apply(preset);
                    minecraft.execute(this::rebuildWidgets);
                }, null));
        l.header("Ghosts and marks");
        for (Palette.Entry e : List.of(Palette.Entry.GHOST, Palette.Entry.WRONG, Palette.Entry.EXTRA, Palette.Entry.HELPER, Palette.Entry.BLOCK_ENTITY)) {
            colorRow(l, p, e);
        }
        l.header("Boxes and outlines");
        for (Palette.Entry e : List.of(Palette.Entry.BOX, Palette.Entry.BOX_HOVER, Palette.Entry.BOX_LOCKED, Palette.Entry.SELECTION)) colorRow(l, p, e);
    }

    /** Every colour in a row of blocks, a quick look at the whole palette. */
    private static Component swatchRow(Palette p) {
        MutableComponent m = Component.empty();
        for (Palette.Entry e : Palette.Entry.values()) m.append(Component.literal("█").withColor(p.get(e)));
        return m;
    }

    private void colorRow(OptionList l, Palette p, Palette.Entry e) {
        MutableComponent label = Component.literal("███ ").withColor(p.get(e)).append(Component.literal(Palette.hex(p.get(e))).withColor(Ui.SOFT));
        String tip = p.isDefault(e) ? "Default colour." : "Default: " + Palette.hex(e.defaultRgb);
        l.option(e.label, e.description, Button.builder(label, b -> open(new ColorScreen(this, e))).tooltip(Tooltip.create(Component.literal(tip)))
                .size(100, 20).build());
    }

    // ---- keys -------------------------------------------------------------------------------------------------------

    /** BlockCompanion's keys. */
    private static List<KeyMapping> keys() {
        return new ArrayList<>(Keys.ALL);
    }

    /** The keys used while building, the ones Simple mode lists. */
    private static List<KeyMapping> buildingKeys() {
        return List.of(Keys.LIBRARY, Keys.RESOURCES, Keys.EASY_PLACE, Keys.LAYER_UP, Keys.LAYER_DOWN, Keys.VIEW);
    }

    private void addKeys(OptionList l, boolean simple) {
        l.header(simple ? "While building" : "Keys");
        for (KeyMapping k : simple ? buildingKeys() : keys()) {
            Button key = Button.builder(Component.empty(), b -> selectedKey = k).size(100, 20).build();
            Button reset = Button.builder(Component.literal("Reset"), b -> {
                k.setKey(k.getDefaultKey());
                KeyMapping.resetMapping();
                minecraft.options.save();
            }).tooltip(Tooltip.create(Component.literal("Back to the default key."))).size(36, 20).build();
            Runnable update = () -> {
                key.setMessage(keyLabel(k));
                reset.active = !k.isDefault();
            };
            update.run();
            l.onTick(update);
            if (simple) l.status(() -> Component.translatable(k.getName()), () -> keyNote(k), () -> 0, key);
            else l.status(() -> Component.translatable(k.getName()), () -> keyNote(k), () -> 0, key, reset);
        }
        if (simple) return;
        l.header("Everything else");
        l.option("All game controls", "The game's own key binding screen, with every mod's keys.",
                Ui.button("Controls...", null, b -> open(new KeyBindsScreen(this, minecraft.options))));
    }

    private Component keyLabel(KeyMapping k) {
        if (k == selectedKey) {
            return Component.literal("> ").withColor(Ui.ACCENT).append(k.getTranslatedKeyMessage().copy().withColor(Ui.TEXT))
                    .append(Component.literal(" <").withColor(Ui.ACCENT));
        }
        if (k.isUnbound()) return Component.literal("Not bound").withColor(Ui.MUTED);
        return conflict(k) != null ? k.getTranslatedKeyMessage().copy().withColor(Ui.BAD) : k.getTranslatedKeyMessage();
    }

    private String keyNote(KeyMapping k) {
        if (k == selectedKey) return "Press a key or mouse button; Esc leaves it unbound.";
        KeyMapping other = conflict(k);
        if (other != null) return "Also used by: " + Component.translatable(other.getName()).getString();
        return k.isDefault() ? "" : "Default: " + k.getDefaultKey().getDisplayName().getString();
    }

    private KeyMapping conflict(KeyMapping k) {
        if (k.isUnbound()) return null;
        for (KeyMapping other : minecraft.options.keyMappings) {
            // Debug (F3 +) and spectator keys only count in their own situation.
            if (other == k || other.getCategory() == KeyMapping.Category.DEBUG || other.getCategory() == KeyMapping.Category.SPECTATOR) continue;
            if (k.same(other)) return other;
        }
        return null;
    }

    private void bind(InputConstants.Key key) {
        selectedKey.setKey(key);
        selectedKey = null;
        KeyMapping.resetMapping();
        minecraft.options.save();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (selectedKey != null) {
            bind(event.isEscape() ? InputConstants.UNKNOWN : InputConstants.getKey(event));
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (selectedKey != null) {
            bind(InputConstants.Type.MOUSE.getOrCreate(event.button()));
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------

    private static String toolName(String id) {
        if (id == null || id.isBlank()) return "Off";
        Identifier rl = Identifier.tryParse(id);
        if (rl == null) return id;
        try {
            return new ItemStack(BuiltInRegistries.ITEM.getValue(rl)).getHoverName().getString();
        } catch (RuntimeException e) {
            // Outside a world (the title screen's mod list) item data isn't loaded yet: name it from its id.
            StringBuilder name = new StringBuilder();
            for (String word : rl.getPath().split("_")) {
                if (word.isEmpty()) continue;
                if (!name.isEmpty()) name.append(' ');
                name.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
            return name.toString();
        }
    }
}

package io.blockcompanion.client.hud;

import io.blockcompanion.client.BlockCompanionClient;
import io.blockcompanion.client.ClientConfig;
import io.blockcompanion.client.LoadedPlacement;
import io.blockcompanion.client.StateMapper;
import io.blockcompanion.client.chests.ChestTracker;
import io.blockcompanion.client.easyplace.EasyPlace;
import io.blockcompanion.client.tool.SelectionTool;
import io.blockcompanion.core.compare.Compare;
import io.blockcompanion.core.hud.HudLayout;
import io.blockcompanion.core.items.Items;
import io.blockcompanion.core.placement.Layers;
import io.blockcompanion.core.placement.PlacementLock;
import io.blockcompanion.core.placement.ToolMode;
import io.blockcompanion.core.progress.ProgressTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The HUD, in three movable pieces (see {@link HudLayout} and the HUD editor):
 * <ul>
 *   <li>the <b>info panel</b>, in the game's tooltip frame like Jade's: the schematic, its progress bar, how many are
 *   wrong and the current layer; Advanced mode adds blocks left, the held block with how many are left and how many the
 *   linked chests hold, and a status line (locks, easy place, chests);</li>
 *   <li>the <b>crosshair hint</b>: small text without a background just left of the crosshair, saying what a wrong
 *   block should be or which block a ghost is;</li>
 *   <li>the <b>tool panel</b>, in the same frame while the selection tool is in hand: the controls that work on what
 *   you look at (a box, a chest, the selection, or nothing); Advanced lists a few more.</li>
 * </ul>
 */
public final class Hud {
    private static final int BAR_W = 96;
    private static final int PAD = 4;
    private static final int GREY = 0xFFA8A8A8, WHITE = 0xFFFFFFFF, YELLOW = 0xFFFFE27A, GREEN = 0xFF8CE07A, RED = 0xFFFF8A80;

    private Hud() {
    }

    /**
     * One line of the panel: an optional item icon, a text, an optional bar under it (or alone, when the text is
     * empty), and an optional grey note. A key row has the key in grey as its text and what it does, in white, as its
     * note, lined up under the other key rows' notes.
     */
    record Row(ItemStack icon, String text, int color, double bar, String note, boolean key) {
        Row(ItemStack icon, String text, int color, double bar, String note) {
            this(icon, text, color, bar, note, false);
        }

        static Row text(String text, int color) {
            return new Row(ItemStack.EMPTY, text, color, -1, null);
        }

        static Row key(String key, String action) {
            return new Row(ItemStack.EMPTY, key, GREY, -1, action, true);
        }

        int height() {
            int h = icon.isEmpty() ? 10 : 16;
            if (bar >= 0) h = Math.max(h, (text.isEmpty() ? 2 : 10) + Bars.HEIGHT + 2);
            return h;
        }

        int width(Font font, int keyW) {
            int w = (icon.isEmpty() ? 0 : 18) + (key ? keyW : font.width(text));
            if (bar >= 0) w = Math.max(w, (icon.isEmpty() ? 0 : 18) + BAR_W + 4 + font.width(pct(bar)));
            if (note != null) w += 6 + font.width(note);
            return w;
        }
    }

    public static void render(GuiGraphicsExtractor g, EasyPlace easy) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.player == null || mc.gui.screen() instanceof io.blockcompanion.client.screen.HudEditorScreen) return;
        ClientConfig config = BlockCompanionClient.config();
        HudLayout layout = config.hud;
        // During the tutorial only its own panel and the crosshair hint show.
        boolean tutorial = io.blockcompanion.client.Tutorial.active();
        // The tool panel doesn't need a schematic: the selection tool works without one.
        if (!tutorial && BlockCompanionClient.toolPanelShown() && SelectionTool.holding(mc.player)) {
            drawPanel(g, mc.font, layout.get(HudLayout.Element.TOOL), toolRows(config));
        }
        LoadedPlacement lp = BlockCompanionClient.focus();
        if (lp == null) {
            List<LoadedPlacement> shown = BlockCompanionClient.shownHere();
            if (!shown.isEmpty()) lp = shown.get(shown.size() - 1);
        }
        if (lp == null) return;
        if (!tutorial && config.progressHud && layout.get(HudLayout.Element.PANEL).enabled()) drawPanel(g, mc.font, layout.get(HudLayout.Element.PANEL), rows(mc, lp));
        if (config.crosshairHint && layout.get(HudLayout.Element.HINT).enabled()) {
            Hint h = hint(mc, easy);
            if (h != null) drawHint(g, mc.font, layout.get(HudLayout.Element.HINT), h.text, h.color);
        }
    }

    // ---- the panel ------------------------------------------------------------------------------------------------

    static List<Row> rows(Minecraft mc, LoadedPlacement lp) {
        boolean advanced = BlockCompanionClient.config().advanced;
        List<Row> rows = new ArrayList<>();
        List<LoadedPlacement> all = BlockCompanionClient.placements();
        String title = lp.shortName();
        String count = advanced && all.size() > 1 ? (all.indexOf(lp) + 1) + "/" + all.size() : null;
        ProgressTracker t = lp.progress().tracker();
        if (t == null) {
            rows.add(new Row(ItemStack.EMPTY, title, WHITE, -1, count));
            return rows;
        }
        ProgressTracker.Totals all_ = t.totals();
        rows.add(new Row(ItemStack.EMPTY, title, all_.complete() ? YELLOW : WHITE, -1, count));
        if (advanced) {
            String left = all_.left() == 0 ? "done" : String.format(Locale.ROOT, "%,d left", all_.left());
            if (all_.wrong() > 0) left += String.format(Locale.ROOT, " · %,d wrong", all_.wrong());
            rows.add(new Row(ItemStack.EMPTY, left, all_.wrong() > 0 ? RED : GREY, all_.fraction(), null));
        } else {
            rows.add(new Row(ItemStack.EMPTY, "", WHITE, all_.fraction(), null));
            if (all_.wrong() > 0) rows.add(Row.text(String.format(Locale.ROOT, "%,d wrong", all_.wrong()), RED));
        }

        Layers layers = lp.layers;
        if (!layers.showsAll()) {
            int level = layers.level();
            ProgressTracker.Totals lt = t.totals(level, level);
            String text = "Layer " + (level + 1) + " of " + lp.placement.localSizeY()
                    + (advanced ? (layers.mode() == Layers.Mode.SINGLE ? " (single)" : "") + " · Y " + (lp.placement.worldBox().minY() + level) : "");
            rows.add(new Row(ItemStack.EMPTY, text, GREY, lt.fraction(), null));
        }
        if (!advanced) return rows;

        String held = BlockCompanionClient.helperItem();
        if (held != null) {
            ProgressTracker.ItemProgress ip = t.item(held);
            if (ip.needed() > 0) {
                long inChests = ChestTracker.get().totals().getOrDefault(held, 0L);
                String text = ip.left() == 0 ? name(held) + ": all placed" : String.format(Locale.ROOT, "%s: %,d left", name(held), ip.left());
                if (!layers.showsAll()) {
                    ProgressTracker.ItemProgress onLayer = t.item(held, layers.level(), layers.level());
                    if (onLayer.needed() > 0) text += String.format(Locale.ROOT, " (%,d here)", onLayer.left());
                }
                String note = inChests > 0 ? String.format(Locale.ROOT, "%,d in chests", inChests) : null;
                rows.add(new Row(stack(held), text, ip.left() == 0 ? GREEN : YELLOW, -1, note));
            }
        }

        String auto = BlockCompanionClient.easyPlace().autoStatus();
        if (auto != null) rows.add(Row.text(auto, auto.equals("Auto place on") ? GREEN : GREY));
        List<String> status = new ArrayList<>();
        if (!lp.locks.isEmpty()) status.add(PlacementLock.describe(lp.locks));
        if (!lp.visible) status.add("hidden");
        if (lp.live) status.add("live from BlockDesigner");
        if (!BlockCompanionClient.config().easyPlace) status.add("Easy place off");
        int chests = ChestTracker.get().chests().size();
        if (chests > 0 && BlockCompanionClient.config().countChests) status.add(chests + (chests == 1 ? " chest" : " chests"));
        if (lp.progress().pendingScans() > 0 && t.unseenSections() > 0) status.add("checking the world...");
        else if (t.lastSeenSections() > 0) status.add("some parts as last seen");
        if (!status.isEmpty()) {
            String line = String.join(" · ", status);
            rows.add(Row.text(Character.toUpperCase(line.charAt(0)) + line.substring(1), 0xFF8A8A8A));
        }
        return rows;
    }

    /** Sample rows for the HUD editor when nothing is loaded. */
    static List<Row> sampleRows() {
        if (!BlockCompanionClient.config().advanced) {
            return List.of(new Row(ItemStack.EMPTY, "Watchtower", WHITE, -1, null), new Row(ItemStack.EMPTY, "", WHITE, 0.64, null),
                    Row.text("12 wrong", RED));
        }
        return List.of(new Row(ItemStack.EMPTY, "Watchtower", WHITE, -1, "1/2"),
                new Row(ItemStack.EMPTY, "9,313 left · 12 wrong", RED, 0.64, null),
                new Row(ItemStack.EMPTY, "Layer 5 of 32 · Y 68", GREY, 0.3, null),
                new Row(new ItemStack(net.minecraft.world.item.Items.STONE_BRICKS), "Stone Bricks: 214 left", YELLOW, -1, "320 in chests"),
                Row.text("Locked in place · 3 chests", 0xFF8A8A8A));
    }

    /** The widest key of the key rows, so their actions line up. */
    private static int keyWidth(Font font, List<Row> rows) {
        int w = 0;
        for (Row r : rows) if (r.key()) w = Math.max(w, font.width(r.text()));
        return w;
    }

    /** The panel's size at scale 1. */
    static int[] measure(Font font, List<Row> rows) {
        int w = 0, h = 0, keyW = keyWidth(font, rows);
        for (Row r : rows) {
            w = Math.max(w, r.width(font, keyW));
            h += r.height() + 1;
        }
        return new int[]{w + 2 * PAD, h - 1 + 2 * PAD};
    }

    /** Draws the panel where the layout puts it; returns its box on screen {x, y, w, h}. */
    static int[] drawPanel(GuiGraphicsExtractor g, Font font, HudLayout.Placement at, List<Row> rows) {
        int[] size = measure(font, rows);
        float s = at.scale();
        int w = Math.round(size[0] * s), h = Math.round(size[1] * s);
        int[] tl = at.topLeft(g.guiWidth(), g.guiHeight(), w, h);
        g.pose().pushMatrix();
        g.pose().translate(tl[0], tl[1]);
        g.pose().scale(s, s);
        // The frame sits 3 px inside the box: the game draws a tooltip's frame around the content.
        TooltipRenderUtil.extractTooltipBackground(g, 3, 3, size[0] - 6, size[1] - 6, null);
        int y = PAD, keyW = keyWidth(font, rows);
        for (Row r : rows) {
            int x = PAD;
            int rh = r.height();
            if (!r.icon().isEmpty()) {
                g.item(r.icon(), x, y + (rh - 16) / 2);
                x += 18;
            }
            int ty = r.bar() >= 0 ? y : y + (rh - 8) / 2;
            g.text(font, r.text(), x, ty, r.color(), true);
            if (r.note() != null) {
                g.text(font, r.note(), x + (r.key() ? keyW : font.width(r.text())) + 6, ty, r.key() ? WHITE : GREY, true);
            }
            if (r.bar() >= 0) {
                int by = r.text().isEmpty() ? y + 2 : y + 10;
                if (r.bar() >= 1) Bars.solid(g, x, by, BAR_W, 1, 0xFFFFD75A);
                else Bars.gradient(g, x, by, BAR_W, r.bar());
                g.text(font, pct(r.bar()), x + BAR_W + 4, by - 2, WHITE, true);
            }
            y += rh + 1;
        }
        g.pose().popMatrix();
        return new int[]{tl[0], tl[1], w, h};
    }

    // ---- the tool panel -------------------------------------------------------------------------------------------

    /** What the tool is pointed at, for the tool panel. */
    private enum Aim {
        SELECTION, BOX, CHEST, NOTHING
    }

    private static Aim aim(Minecraft mc) {
        if (BlockCompanionClient.selectionLookedAt()) return Aim.SELECTION;
        if (BlockCompanionClient.hovered() != null) return Aim.BOX;
        if (mc.level != null && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && ChestTracker.isContainer(mc.level, hit.getBlockPos())) return Aim.CHEST;
        return Aim.NOTHING;
    }

    /**
     * The tool panel: the tool's name, then the controls that work on what it is pointed at (a placement's box, a chest,
     * the save selection, or nothing). Advanced adds the mode to the title and a few more controls.
     */
    static List<Row> toolRows(ClientConfig config) {
        Minecraft mc = Minecraft.getInstance();
        boolean advanced = config.advanced;
        Aim aim = aim(mc);
        ToolMode m = config.toolMode;
        ClientConfig.Modifier move = config.moveModifier, turn = config.rotateModifier;
        List<Row> rows = new ArrayList<>();
        ItemStack tool = stack(config.toolItem);
        String name = tool.isEmpty() ? "Stick" : tool.getHoverName().getString();
        String title = !advanced ? name : aim == Aim.SELECTION ? name + ": Selection" : aim == Aim.BOX ? name + ": " + m.label : name;
        rows.add(new Row(tool.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.STICK) : tool, title, WHITE, -1, null));
        boolean on = move != ClientConfig.Modifier.NONE;
        switch (aim) {
            case BOX -> {
                if (on) rows.add(Row.key(move.label() + "+scroll", m.verb));
                if (turn != ClientConfig.Modifier.NONE && turn != move) rows.add(Row.key(turn.label() + "+scroll", "turn"));
                if (advanced) {
                    if (!io.blockcompanion.client.Keys.MIRROR.isUnbound()) rows.add(Row.key(io.blockcompanion.client.Keys.MIRROR.getTranslatedKeyMessage().getString(), "mirror"));
                    if (!io.blockcompanion.client.Keys.UNDO.isUnbound()) rows.add(Row.key("Ctrl+" + BlockCompanionClient.keyName("undo"), "undo"));
                }
            }
            case CHEST -> {
                if (config.linkModifier != ClientConfig.Modifier.NONE) {
                    rows.add(Row.key(config.linkModifier.label() + "+right-click", advanced ? "link this chest" : "link chest"));
                }
            }
            case SELECTION -> {
                if (!io.blockcompanion.client.Keys.SAVE.isUnbound()) rows.add(Row.key(BlockCompanionClient.keyName("save"), advanced ? "save as .schem" : "save"));
                if (advanced && on) rows.add(Row.key(move.label() + "+scroll", "move it"));
                if (config.clearModifier != ClientConfig.Modifier.NONE) rows.add(Row.key(config.clearModifier.label() + "+right-click", advanced ? "clear it" : "clear"));
            }
            case NOTHING -> {
                if (config.cornerModifier != ClientConfig.Modifier.NONE) {
                    if (advanced) {
                        rows.add(Row.key(config.cornerModifier.label() + "+left-click", "corner 1"));
                        rows.add(Row.key(config.cornerModifier.label() + "+right-click", "corner 2"));
                    } else {
                        rows.add(Row.key(config.cornerModifier.label() + "+click", "mark corners"));
                    }
                }
            }
        }
        return rows;
    }

    // ---- the crosshair hint ---------------------------------------------------------------------------------------

    record Hint(String text, int color) {
    }

    static Hint hint(Minecraft mc, EasyPlace easy) {
        String h = easy.hint();
        if (h != null) return new Hint(h, YELLOW);
        String wrong = wrongHint(mc);
        if (wrong != null) return new Hint(wrong, RED);
        EasyPlace.Target t = easy.target();
        if (t != null) return new Hint(describe(t.want(), t.wantMc()), 0xFFE0E8FF);
        return null;
    }

    /** Draws the hint's text where the layout puts it; returns its box {x, y, w, h}. */
    static int[] drawHint(GuiGraphicsExtractor g, Font font, HudLayout.Placement at, String text, int color) {
        float s = at.scale();
        int w = Math.round(font.width(text) * s), h = Math.round(8 * s);
        int[] tl = at.topLeft(g.guiWidth(), g.guiHeight(), w, h);
        g.pose().pushMatrix();
        g.pose().translate(tl[0], tl[1]);
        g.pose().scale(s, s);
        g.text(font, text, 0, 0, color, true);
        g.pose().popMatrix();
        return new int[]{tl[0], tl[1], w, h};
    }

    /** "Should be Oak Stairs · facing north" while looking at a wrong block of a shown schematic. */
    private static String wrongHint(Minecraft mc) {
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
        net.minecraft.core.BlockPos p = hit.getBlockPos();
        for (LoadedPlacement lp : BlockCompanionClient.shownHere()) {
            if (!lp.placement.worldBox().contains(p.getX(), p.getY(), p.getZ())) continue;
            if (!lp.layers.isVisible(p.getY() - lp.placement.worldBox().minY())) continue;
            io.blockcompanion.core.model.BlockState want = lp.placement.stateAt(p.getX(), p.getY(), p.getZ());
            io.blockcompanion.core.model.BlockState have = StateMapper.toCore(mc.level.getBlockState(p));
            Compare.Result r = Compare.classify(want, have);
            if (r == Compare.Result.EXTRA) return "Not in the schematic";
            if (r == Compare.Result.WRONG) return "Should be " + describe(want, StateMapper.toMc(want));
        }
        return null;
    }

    /** A block's name and how it faces: "Oak Stairs · facing north, top". */
    static String describe(io.blockcompanion.core.model.BlockState want, net.minecraft.world.level.block.state.BlockState mcWant) {
        String name = mcWant == null ? Items.pretty(want.name()) : mcWant.getBlock().getName().getString();
        StringBuilder how = new StringBuilder();
        for (String prop : new String[]{"facing", "half", "type", "axis", "hinge", "face"}) {
            String v = want.get(prop);
            if (v == null) continue;
            if (!how.isEmpty()) how.append(", ");
            how.append(prop.equals("axis") ? "axis " + v : prop.equals("facing") ? "facing " + v : v);
        }
        return name + (how.isEmpty() ? "" : " · " + how);
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------

    static String pct(double f) {
        if (f >= 1) return "100%";
        return String.format(Locale.ROOT, "%.0f%%", Math.min(99, Math.floor(f * 100)));
    }

    private static ItemStack stack(String id) {
        Identifier rl = Identifier.tryParse(id);
        if (rl == null) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.getValue(rl);
        return item == net.minecraft.world.item.Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    private static String name(String id) {
        ItemStack s = stack(id);
        return s.isEmpty() ? Items.pretty(id) : s.getHoverName().getString();
    }

    private static ProgressTracker iconTracker;
    private static ItemStack icon = ItemStack.EMPTY;

    /** The panel's icon: the schematic's most common block (worked out once per schematic). */
    private static ItemStack iconFor(LoadedPlacement lp) {
        ProgressTracker t = lp.progress().tracker();
        if (t == null) return new ItemStack(net.minecraft.world.item.Items.MAP);
        if (t == iconTracker) return icon;
        iconTracker = t;
        String best = null;
        long most = -1;
        for (var e : t.items().entrySet()) {
            if (e.getValue().needed() > most) {
                most = e.getValue().needed();
                best = e.getKey();
            }
        }
        ItemStack s = best == null ? ItemStack.EMPTY : stack(best);
        icon = s.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.MAP) : s;
        return icon;
    }
}

/*
 * This file is part of Baritone.
 *
 * Baritone is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Baritone is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Baritone.  If not, see <https://www.gnu.org/licenses/>.
 */

package baritone.utils.menu;

import baritone.Baritone;
import baritone.api.BaritoneAPI;
import baritone.api.Settings;
import baritone.api.cache.IWaypoint;
import baritone.api.cache.IWorldData;
import baritone.api.command.ICommand;
import baritone.api.process.IBaritoneProcess;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMeta;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.SettingsUtil;
import baritone.cache.UnbreakableBlocks;
import baritone.cache.WorldData;
import baritone.utils.menu.MenuWidgets.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.FittingMultiLineTextWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static baritone.utils.menu.MenuWidgets.*;

/**
 * Everything that people do the most, and a page that explains the rest, so that they don't have to type commands in chat.
 *
 * @see Settings#menuKey
 */
public final class BaritoneMenu extends Screen {

    private static final int GAP = 4;
    private static final int PADDING = 8;
    private static final int HEADER = 28;
    private static final int SIDEBAR_WIDTH = 68;

    private enum Page {
        MINE("Mine"), GO("Go"), DIG("Dig"), BARRIERS("Barriers"), SETTINGS("Settings"), COMMANDS("Commands");

        private final String title;

        Page(String title) {
            this.title = title;
        }
    }

    /**
     * What the text box and the rows of the Mine page are for
     */
    private enum Mode {
        LIST("What to mine, such as: diamonds, oak logs"), LOAD("Find a preset"), SAVE("Name for this preset");

        private final String hint;

        Mode(String hint) {
            this.hint = hint;
        }
    }

    private record Label(Supplier<String> text, int x, int y, int color) {}

    // remembered for the next time the menu is opened
    private static Page page = Page.MINE;
    private static BetterBlockPos corner1;
    private static BetterBlockPos corner2;
    private static Level cornerLevel;

    private final Baritone baritone;
    private final BlockSearch search = new BlockSearch();
    private final Map<Block, String> typedAs = new HashMap<>(); // what was corrected
    private final List<Label> labels = new ArrayList<>();
    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    // the page, without the header and the sidebar
    private int x;
    private int y;
    private int w;
    private int bottom;

    private FlatButton primary; // what Enter does in the other text boxes
    private FlatButton pause;
    private FlatButton stop;
    private Rows rows; // of the page that has them
    private EditBox input; // the main text box of the page
    private Runnable submit; // what Enter does in it
    private String typed = "";
    private EditBox amount;
    private FlatButton mine;
    private FlatButton play;
    private FlatButton clear;
    private FlatButton save;
    private FlatButton presets;
    private Mode mode = Mode.LIST;
    private List<Block> cleared; // to bring back
    private String deleting; // the preset that's about to be deleted
    private boolean confirming;

    public BaritoneMenu(Baritone baritone) {
        super(Component.literal("Baritone"));
        this.baritone = baritone;
    }

    @Override
    protected void init() {
        this.panelWidth = Math.min(this.width - 16, 400);
        this.panelHeight = Math.min(this.height - 16, 248);
        this.panelX = (this.width - this.panelWidth) / 2;
        this.panelY = (this.height - this.panelHeight) / 2;
        this.x = this.panelX + SIDEBAR_WIDTH + PADDING;
        this.y = this.panelY + HEADER + PADDING;
        this.w = this.panelWidth - SIDEBAR_WIDTH - 2 * PADDING;
        this.bottom = this.panelY + this.panelHeight - PADDING;
        this.labels.clear();
        this.rows = null;
        this.input = null;
        this.submit = null;
        this.primary = null;
        this.mine = null;
        this.play = null;
        this.confirming = false;

        // first, so that the page is what the keyboard reaches first
        switch (page) {
            case MINE -> minePage();
            case GO -> goPage();
            case DIG -> digPage();
            case BARRIERS -> barriersPage();
            case SETTINGS -> settingsPage();
            case COMMANDS -> commandsPage();
        }
        int navY = this.panelY + HEADER + PADDING;
        for (Page each : Page.values()) {
            addRenderableWidget(new FlatButton(this.panelX, navY, SIDEBAR_WIDTH, each.title, Style.NAV, () -> page == each, () -> {
                page = each;
                this.mode = Mode.LIST;
                this.typed = "";
                rebuildWidgets();
            }));
            navY += 22;
        }
        final int right = this.panelX + this.panelWidth - PADDING;
        this.pause = button(right - 50 - GAP - 50, this.panelY + 4, 50, "Pause", Style.QUIET, () -> run(isPaused() ? "resume" : "pause"));
        this.stop = button(right - 50, this.panelY + 4, 50, "Stop", Style.QUIET, () -> run("stop"));
    }

    @Override
    protected void setInitialFocus() {
        if (this.input != null) {
            setInitialFocus(this.input);
        }
    }

    // Mine

    private void minePage() {
        this.input = box(this.x, this.y, this.w, this.mode.hint, this.mode == Mode.SAVE ? 32 : 4096);
        this.input.setValue(this.typed);
        this.input.setResponder(value -> {
            this.typed = value;
            showList();
        });
        this.submit = () -> {
            if (this.mode == Mode.SAVE) {
                savePreset(this.typed);
            } else if (this.rows.getSelected() != null) {
                this.rows.getSelected().open();
            } else {
                addTyped();
            }
        };
        final int footer = this.bottom - 20;
        final int tools = footer - 20 - GAP;
        this.rows = addRenderableWidget(new Rows(this.x, this.y + 20 + GAP, this.w, tools - 2 * GAP - this.y - 20));

        final int third = (this.w - 2 * GAP) / 3;
        this.presets = button(this.x, tools, third, this.mode == Mode.LIST ? "Presets" : "Back", Style.QUIET, () -> mineMode(this.mode == Mode.LIST ? Mode.LOAD : Mode.LIST));
        this.save = button(this.x + third + GAP, tools, third, this.mode == Mode.SAVE ? "Save" : "Save preset", Style.QUIET, () -> {
            if (this.mode == Mode.SAVE) {
                savePreset(this.typed);
            } else if (this.mode == Mode.LOAD || addTyped()) {
                mineMode(Mode.SAVE);
            }
        });
        this.clear = button(this.x + this.w - third, tools, third, "Clear list", Style.QUIET, () -> {
            final List<Block> before = mineList();
            setMineList(this.cleared == null ? new ArrayList<>() : this.cleared);
            this.cleared = mineList().isEmpty() ? before : null;
            mineMode(Mode.LIST);
        });

        this.amount = box(this.x, footer, 74, "How many?", 5);
        final int buttons = this.w - 74 - 2 * GAP;
        this.mine = button(this.x + 74 + GAP, footer, buttons / 2, "Mine", Style.PRIMARY, () -> {
            if (this.mode != Mode.LIST || addTyped()) {
                final int limit = number(this.amount);
                onClose();
                run("stop");
                BaritoneAPI.getProvider().getWorldScanner().repack(baritone.getPlayerContext());
                baritone.getMineProcess().mine(limit, wanted());
            }
        });
        this.primary = this.mine;
        this.play = button(this.x + this.w - (buttons - buttons / 2), footer, buttons - buttons / 2, "Play for me", Style.QUIET, () -> {
            if (this.mode != Mode.LIST || addTyped()) {
                onClose();
                run("stop");
                baritone.getRoutineProcess().start(wanted());
            }
        });
        showList();
    }

    private static List<Block> mineList() {
        return Baritone.settings().menuMineList.value;
    }

    /**
     * @return The list on this page
     */
    private static List<Block> list() {
        return page == Page.BARRIERS ? Baritone.settings().blocksToDisallowBreaking.value : mineList();
    }

    private static BlockOptionalMetaLookup wanted() {
        return new BlockOptionalMetaLookup(mineList().stream().map(BlockOptionalMeta::new).toList(), Baritone.settings().mineDropsConsiderSilkTouch.value);
    }

    private void showList() {
        this.rows.clear();
        if (this.mode != Mode.LIST) {
            showPresets();
            return;
        }
        if (this.typed.isBlank()) {
            for (BlockSearch.Kind kind : this.search.kindsOf(list())) {
                final String was = this.typedAs.get(kind.blocks().get(0));
                this.rows.add(new Row(kind.icon(), kind.name(), 0, was == null ? "" : "you typed \"" + was + "\"", TEXT, null, () -> {
                    final double scroll = this.rows.scrollAmount();
                    final List<Block> blocks = new ArrayList<>(list());
                    blocks.removeAll(kind.blocks());
                    setList(blocks);
                    showList();
                    this.rows.setScrollAmount(scroll);
                }));
            }
            if (page == Page.BARRIERS && !unbreakable().positions().isEmpty()) {
                final int found = unbreakable().positions().size();
                this.rows.add(new Row(null, "Found while digging", 0, found + (found == 1 ? " block" : " blocks") + " here", TEXT, null, () -> {
                    unbreakable().forget();
                    showList();
                }));
            }
            return;
        }
        final List<BlockSearch.Match> matches = this.search.parse(this.typed);
        final List<BlockSearch.Kind> suggestions = matches.size() == 1 ? this.search.suggest(matches.get(0).typed(), 20) : List.of();
        for (BlockSearch.Kind kind : suggestions) {
            this.rows.add(new Row(kind.icon(), kind.name(), 0, kind.blocks().size() > 2 ? kind.blocks().size() + " blocks" : "", TEXT, () -> {
                add(kind, null);
                this.input.setValue("");
            }, null));
        }
        if (!suggestions.isEmpty()) {
            this.rows.highlight(0);
            return;
        }
        for (BlockSearch.Match match : matches) {
            if (match.kinds().isEmpty()) {
                this.rows.add(new Row(null, "Nothing is called \"" + match.typed() + "\"", 0, "", WARNING, null, null));
            }
            for (BlockSearch.Kind kind : match.kinds()) {
                this.rows.add(new Row(kind.icon(), kind.name(), 0, match.corrected() ? "for \"" + match.typed() + "\"" : "", TEXT, this::addTyped, null));
            }
        }
    }

    private void mineMode(Mode mode) {
        this.mode = mode;
        this.typed = "";
        this.deleting = null;
        rebuildWidgets();
    }

    private static Map<String, List<Block>> presets() {
        return Baritone.settings().menuMinePresets.value;
    }

    private void showPresets() {
        final String wanted = this.typed.trim().toLowerCase(Locale.ROOT);
        for (String name : new TreeSet<>(presets().keySet())) {
            if (this.mode == Mode.LOAD && !name.toLowerCase(Locale.ROOT).contains(wanted)) {
                continue;
            }
            final List<BlockSearch.Kind> kinds = this.search.kindsOf(presets().get(name));
            final String detail = name.equals(this.deleting) ? "Click x again to delete" : this.mode == Mode.SAVE ? "Click to replace"
                    : kinds.stream().map(BlockSearch.Kind::name).collect(Collectors.joining(", "));
            this.rows.add(new Row(kinds.isEmpty() ? null : kinds.get(0).icon(), name, 0, detail, TEXT, () -> {
                if (this.mode == Mode.SAVE) {
                    savePreset(name);
                } else {
                    setMineList(new ArrayList<>(presets().get(name)));
                    mineMode(Mode.LIST);
                }
            }, () -> {
                if (name.equals(this.deleting)) {
                    this.deleting = null;
                    setPreset(name, null);
                } else {
                    this.deleting = name;
                }
                showList();
            }));
        }
        if (this.mode == Mode.LOAD && !wanted.isEmpty()) {
            this.rows.highlight(0);
        }
    }

    private void savePreset(String typedName) {
        final String name = typedName.replaceAll("[,>\\s]+", " ").trim(); // the settings file uses these
        if (!name.isEmpty()) {
            setPreset(name, new ArrayList<>(mineList()));
            mineMode(Mode.LOAD); // shows that it's there
        }
    }

    private static void setPreset(String name, List<Block> blocks) {
        final Map<String, List<Block>> presets = new HashMap<>(presets());
        if (blocks == null) {
            presets.remove(name);
        } else {
            presets.put(name, blocks);
        }
        Baritone.settings().menuMinePresets.value = presets; // a new map, because the default one has to stay empty
        SettingsUtil.save(Baritone.settings());
    }

    /**
     * Moves what was typed to the list, except for what makes no sense, which stays to be fixed
     *
     * @return Whether there is something on the list, and nothing to fix
     */
    private boolean addTyped() {
        final StringJoiner unknown = new StringJoiner(", ");
        for (BlockSearch.Match match : this.search.parse(this.typed)) {
            if (match.kinds().isEmpty()) {
                unknown.add(match.typed());
            }
            match.kinds().forEach(kind -> add(kind, match.corrected() ? match.typed() : null));
        }
        this.input.setValue(unknown.toString());
        return unknown.length() == 0 && !list().isEmpty();
    }

    private void add(BlockSearch.Kind kind, String correctedFrom) {
        final Set<Block> blocks = new LinkedHashSet<>(list());
        blocks.addAll(kind.blocks());
        setList(new ArrayList<>(blocks));
        if (correctedFrom != null) {
            this.typedAs.put(kind.blocks().get(0), correctedFrom);
        }
    }

    private static void setMineList(List<Block> blocks) {
        Baritone.settings().menuMineList.value = blocks;
        SettingsUtil.save(Baritone.settings());
    }

    private static void setList(List<Block> blocks) {
        if (page == Page.BARRIERS) {
            Baritone.settings().blocksToDisallowBreaking.value = blocks;
            SettingsUtil.save(Baritone.settings());
        } else {
            setMineList(blocks);
        }
    }

    // Barriers

    private void barriersPage() {
        label(() -> "Baritone goes around these blocks", this.x, this.y, MUTED);
        this.input = box(this.x, this.y + 12, this.w, "What not to break, such as: glass, planks", 4096);
        this.input.setValue(this.typed);
        this.input.setResponder(value -> {
            this.typed = value;
            showList();
        });
        this.submit = () -> {
            if (this.rows.getSelected() != null) {
                this.rows.getSelected().open();
            } else {
                addTyped();
            }
        };
        this.rows = addRenderableWidget(new Rows(this.x, this.y + 32 + GAP, this.w, this.bottom - this.y - 32 - GAP));
        showList();
    }

    private UnbreakableBlocks unbreakable() {
        return ((WorldData) baritone.getPlayerContext().worldData()).unbreakable;
    }

    // Go

    private void goPage() {
        label(() -> "Coordinates: x y z, or x z", this.x, this.y, MUTED);
        this.input = box(this.x, this.y + 12, this.w - 60 - GAP, "100 70 100", 64);
        final FlatButton go = button(this.x + this.w - 60, this.y + 12, 60, "Go", Style.PRIMARY, () -> runAndClose("goto " + coordinates()));
        go.active = false;
        this.input.setResponder(value -> go.active = coordinates().matches("((-?\\d{1,8}|~-?\\d{0,8})( |$)){2,3}"));
        this.submit = () -> {
            if (go.active) {
                runAndClose("goto " + coordinates());
            }
        };
        label(() -> "You are at " + spaced(baritone.getPlayerContext().playerFeet()), this.x, this.y + 38, MUTED);

        final int below = this.y + 62;
        final int half = (this.w - GAP) / 2;
        final IWaypoint home = home();
        button(this.x, below, half, "Go home", Style.QUIET, () -> runAndClose("home")).active = home != null;
        button(this.x + half + GAP, below, this.w - half - GAP, "Set home here", Style.QUIET, () -> {
            run("sethome");
            rebuildWidgets();
        });
        label(() -> home == null ? "No home set yet" : "Home is at " + spaced(home.getLocation()), this.x, below + 26, MUTED);
        button(this.x, below + 50, this.w, "Get me out of this cave", Style.QUIET, () -> runAndClose("surface"));
    }

    private String coordinates() {
        return this.input.getValue().trim().replaceAll("[,\\s]+", " ");
    }

    private IWaypoint home() {
        final IWorldData world = baritone.getWorldProvider().getCurrentWorld();
        return world == null ? null : world.getWaypoints().getMostRecentByTag(IWaypoint.Tag.HOME);
    }

    private static String spaced(BetterBlockPos pos) {
        return pos.x + " " + pos.y + " " + pos.z;
    }

    // Dig

    private void digPage() {
        final int third = (this.w - 2 * GAP) / 3;
        label(() -> "Tunnel, the way you are facing", this.x, this.y, TEXT);
        final String[] names = {"Height", "Width", "Length"};
        final String[] defaults = {"3", "3", "50"};
        final EditBox[] size = new EditBox[3];
        for (int i = 0; i < 3; i++) {
            final int at = this.x + i * (third + GAP);
            final String name = names[i];
            label(() -> name, at, this.y + 14, MUTED);
            size[i] = box(at, this.y + 25, third, name, 3);
            size[i].setValue(defaults[i]);
        }
        final FlatButton dig = button(this.x, this.y + 49, this.w, "Dig tunnel", Style.PRIMARY, () ->
                runAndClose("tunnel " + size[0].getValue() + " " + size[1].getValue() + " " + size[2].getValue()));
        this.primary = dig;
        for (EditBox box : size) {
            box.setResponder(value -> dig.active = number(size[0]) >= 2 && number(size[1]) >= 1 && number(size[2]) >= 1);
        }

        final Level level = baritone.getPlayerContext().world();
        if (cornerLevel != level) { // never dig up the same place in another world
            cornerLevel = level;
            corner1 = null;
            corner2 = null;
        }
        final int below = this.y + 80;
        final int half = (this.w - GAP) / 2;
        label(() -> "Clear an area, corner to corner", this.x, below, TEXT);
        button(this.x, below + 13, half, corner1 == null ? "Set corner 1 here" : "1: " + spaced(corner1), Style.QUIET, () -> {
            corner1 = baritone.getPlayerContext().playerFeet();
            cornersChanged();
        });
        button(this.x + half + GAP, below + 13, this.w - half - GAP, corner2 == null ? "Set corner 2 here" : "2: " + spaced(corner2), Style.QUIET, () -> {
            corner2 = baritone.getPlayerContext().playerFeet();
            cornersChanged();
        });
        final boolean ready = corner1 != null && corner2 != null;
        final long blocks = !ready ? 0 : (Math.abs((long) corner1.x - corner2.x) + 1) * (Math.abs(corner1.y - corner2.y) + 1) * (Math.abs((long) corner1.z - corner2.z) + 1);
        final FlatButton[] clear = new FlatButton[1];
        clear[0] = button(this.x, below + 37, this.w, ready ? "Clear " + blocks + " spaces" : "Stand in each corner to set it", Style.QUIET, () -> {
            if (this.confirming) {
                select();
                runAndClose("sel cleararea");
            } else {
                this.confirming = true;
                clear[0].setMessage(Component.literal("Remove everything in it? Click again"));
            }
        });
        clear[0].active = ready;

        button(this.x, below + 64, this.w, "Mine everything around me", Style.QUIET, () -> {
            onClose();
            run("stop");
            baritone.getExcavateProcess().excavate(wanted());
        });
        final String veins = this.search.kindsOf(mineList()).stream().map(BlockSearch.Kind::name).collect(Collectors.joining(", "));
        label(() -> veins.isEmpty() ? "To follow veins, list ores under Mine" : "Follows veins of " + veins, this.x, below + 87, MUTED);
    }

    private void cornersChanged() {
        if (corner1 != null && corner2 != null) {
            select(); // shows the outline
        }
        rebuildWidgets();
    }

    private void select() {
        baritone.getSelectionManager().removeAllSelections();
        baritone.getSelectionManager().addSelection(corner1, corner2);
    }

    private static int number(EditBox box) {
        return box.getValue().matches("[0-9]+") ? Integer.parseInt(box.getValue()) : 0;
    }

    // Settings

    private void settingsPage() {
        setting(0, "Act like a player", "Only in worlds that you host", Baritone.settings().playerHabits);
        setting(1, "Smooth camera", "Turn gradually, without snapping", Baritone.settings().smoothLook);
        setting(2, "Free look", "Look around while it walks", Baritone.settings().freeLook);
        setting(3, "Jump while running", "Faster, but uses more food", Baritone.settings().sprintJumping);
        setting(4, "Hold to mine", "Also breaks blocks in between", Baritone.settings().holdToMine);
        setting(5, "Save tools", "Stop before a tool breaks", Baritone.settings().itemSaver);
    }

    private void setting(int row, String label, String detail, Settings.Setting<Boolean> setting) {
        addRenderableWidget(new Switch(this.x, this.y + row * 30, this.w, label, detail, () -> setting.value, () -> {
            setting.value = !setting.value;
            SettingsUtil.save(Baritone.settings());
        }));
    }

    // Commands

    private void commandsPage() {
        this.input = box(this.x, this.y, this.w, "Search commands", 64);
        final int footer = this.bottom - 20;
        final int middle = footer - this.y - 20 - 3 * GAP;
        this.rows = addRenderableWidget(new Rows(this.x, this.y + 20 + GAP, this.w, middle / 2));
        final int detailsY = this.y + 20 + GAP + middle / 2 + GAP;
        final FittingMultiLineTextWidget details = addRenderableWidget(new FittingMultiLineTextWidget(
                this.x, detailsY, this.w, footer - GAP - detailsY, Component.literal("Choose a command to see how to use it."), this.font));
        final EditBox line = box(this.x, footer, this.w - 60 - GAP, "Command to run", 256);
        final FlatButton run = button(this.x + this.w - 60, footer, 60, "Run", Style.PRIMARY, () -> runAndClose(line.getValue().trim().replaceFirst("^#", "")));
        run.active = false;
        this.primary = run;
        line.setResponder(value -> run.active = !value.isBlank());

        final Runnable show = () -> {
            this.rows.clear();
            baritone.getCommandManager().getRegistry().stream()
                    .filter(command -> !command.hiddenFromHelp() && fits(command, this.input.getValue()))
                    .sorted(Comparator.comparing(command -> command.getNames().get(0)))
                    .forEach(command -> this.rows.add(new Row(null, command.getNames().get(0), 78, command.getShortDesc(), TEXT, () -> {
                        details.setMessage(Component.literal(String.join("\n", command.getLongDesc())));
                        details.setScrollAmount(0);
                        line.setValue(command.getNames().get(0) + " ");
                    }, null)));
        };
        this.input.setResponder(value -> {
            show.run();
            this.rows.highlight(0);
        });
        this.submit = () -> {
            if (this.rows.getSelected() != null) {
                this.rows.getSelected().open();
                setFocused(line);
            }
        };
        show.run();
    }

    private static boolean fits(ICommand command, String query) {
        final String wanted = query.trim().toLowerCase(Locale.ROOT);
        return command.getShortDesc().toLowerCase(Locale.ROOT).contains(wanted) || command.getNames().stream()
                .anyMatch(name -> name.toLowerCase(Locale.ROOT).contains(wanted) || FuzzyMatch.score(wanted, name) <= FuzzyMatch.LIMIT);
    }

    // The whole menu

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (this.input != null && getFocused() == this.input) {
            if (event.isPaste()) { // the text box would join the lines together
                this.input.insertText(this.minecraft.keyboardHandler.getClipboard().replaceAll("\\R", ", "));
                return true;
            }
            if (event.isConfirmation() && this.submit != null) {
                this.submit.run();
                return true;
            }
            if (this.rows != null && this.rows.getSelected() != null && (event.isUp() || event.isDown())) {
                this.rows.highlight(event.isUp() ? -1 : 1);
                return true;
            }
        }
        if (event.isConfirmation() && getFocused() instanceof EditBox && this.primary != null && this.primary.active) {
            this.primary.onPress(event);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        final GuiEventListener before = this.input;
        final boolean clicked = super.mouseClicked(event, doubleClick);
        if (this.input != null && (this.input != before || (page == Page.MINE || page == Page.BARRIERS) && getFocused() == this.rows)) {
            setFocused(this.input); // to type right away on a new page, and to keep typing after choosing from the list
        }
        return clicked;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics) {
        super.extractBackground(graphics);
        final int right = this.panelX + this.panelWidth;
        final int end = this.panelY + this.panelHeight;
        graphics.fill(this.panelX, this.panelY, right, end, PANEL);
        graphics.fill(this.panelX, this.panelY, right, this.panelY + HEADER, SIDEBAR);
        graphics.fill(this.panelX, this.panelY + HEADER, this.panelX + SIDEBAR_WIDTH, end, SIDEBAR);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        final boolean busy = current().isPresent();
        this.stop.active = busy;
        this.pause.active = busy;
        this.pause.setMessage(Component.literal(isPaused() ? "Resume" : "Pause"));
        if (page == Page.MINE) {
            final boolean typing = this.mode == Mode.LIST && !this.typed.isBlank();
            if (!mineList().isEmpty()) {
                this.cleared = null;
            }
            this.mine.active = !mineList().isEmpty() || typing;
            this.save.active = this.mode == Mode.SAVE ? !this.typed.isBlank() : this.mine.active;
            this.presets.active = !presets().isEmpty() || this.mode != Mode.LIST;
            this.clear.active = !mineList().isEmpty() || this.cleared != null;
            this.clear.setMessage(Component.literal(this.cleared == null ? "Clear list" : "Undo clear"));
            this.play.active = this.mine.active;
            this.mine.active &= this.amount.getValue().isEmpty() || number(this.amount) > 0;
        }
        super.extractRenderState(graphics);
        graphics.text(this.font, fit(status(), this.pause.getX() - this.panelX - 2 * PADDING), this.panelX + PADDING, this.panelY + 10, busy ? ACCENT : MUTED, false);
        if (this.input != null && getFocused() == this.input && this.input.getValue().isEmpty()) { // Minecraft hides hints here
            graphics.text(this.font, fit(this.input.getMessage().getString(), this.w - 24), this.input.getX() + 12, this.input.getY() + 6, FAINT, false);
        }
        for (Label label : this.labels) {
            graphics.text(this.font, fit(label.text.get(), this.x + this.w - label.x), label.x, label.y, label.color, false);
        }
        if (page == Page.BARRIERS && this.rows.children().isEmpty()) {
            graphics.textWithWordWrap(this.font, Component.literal("Your list is empty. Baritone already knows bedrock, and notices by itself when a block won't break."),
                    this.x + PADDING, this.rows.getY() + PADDING, this.w - 2 * PADDING, MUTED, false);
        }
        if (page == Page.MINE && this.rows.children().isEmpty()) {
            graphics.textWithWordWrap(this.font, Component.literal(switch (this.mode) {
                        case LIST -> "Your list is empty. Type names above, with commas in between, and press Enter. Spelling doesn't have to be right.";
                        case LOAD -> presets().isEmpty() ? "No presets yet. Make a list and press Save preset." : "No preset is called that.";
                        case SAVE -> "Type a name above and press Enter.";
                    }),
                    this.x + PADDING, this.rows.getY() + PADDING, this.w - 2 * PADDING, MUTED, false);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false; // Baritone carries on while you look
    }

    private Optional<IBaritoneProcess> current() {
        return baritone.getPathingControlManager().mostRecentInControl().filter(IBaritoneProcess::isActive);
    }

    private String status() {
        if (isPaused()) {
            return "Paused";
        }
        if (baritone.getRoutineProcess().isActive()) {
            return baritone.getRoutineProcess().displayName0();
        }
        return current().map(process -> process == baritone.getMineProcess() ? "Mining"
                : process == baritone.getBuilderProcess() ? "Digging or building"
                : process == baritone.getCustomGoalProcess() ? "Walking"
                : process.displayName0()).orElse("Ready");
    }

    private boolean isPaused() {
        return current().filter(process -> process.displayName0().equals("Pause/Resume Commands")).isPresent();
    }

    private void run(String command) {
        baritone.getCommandManager().execute(command);
    }

    private void runAndClose(String command) {
        onClose(); // first, because the command may open a screen of its own
        run(command);
    }

    private void label(Supplier<String> text, int x, int y, int color) {
        this.labels.add(new Label(text, x, y, color));
    }

    private FlatButton button(int x, int y, int width, String label, Style style, Runnable action) {
        return addRenderableWidget(new FlatButton(x, y, width, label, style, () -> false, action));
    }

    private EditBox box(int x, int y, int width, String hint, int maxLength) {
        final EditBox box = new EditBox(this.font, x, y, width, 20, Component.literal(hint));
        box.setHint(Component.literal(hint));
        box.setMaxLength(maxLength);
        return addRenderableWidget(box);
    }
}

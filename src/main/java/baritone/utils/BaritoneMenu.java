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

package baritone.utils;

import baritone.Baritone;
import baritone.api.Settings;
import baritone.api.process.IBaritoneProcess;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.SettingsUtil;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Buttons for the commands that people use the most, so that they don't have to type them in chat.
 *
 * @see Settings#menuKey
 */
public final class BaritoneMenu extends Screen {

    private static final int WIDTH = 304;
    private static final int GAP = 4;
    private static final int ROW = 22;

    private static final Map<String, String> ORES = new LinkedHashMap<>();

    static {
        ORES.put("Diamond", "diamond_ore deepslate_diamond_ore");
        ORES.put("Iron", "iron_ore deepslate_iron_ore");
        ORES.put("Gold", "gold_ore deepslate_gold_ore nether_gold_ore");
        ORES.put("Coal", "coal_ore deepslate_coal_ore");
        ORES.put("Copper", "copper_ore deepslate_copper_ore");
        ORES.put("Redstone", "redstone_ore deepslate_redstone_ore");
        ORES.put("Lapis", "lapis_ore deepslate_lapis_ore");
        ORES.put("Emerald", "emerald_ore deepslate_emerald_ore");
    }

    // remembered for the next time the menu is opened
    private static final Set<String> chosenOres = new LinkedHashSet<>(List.of("Diamond"));

    private final Baritone baritone;
    private EditBox destination;
    private EditBox amount;
    private EditBox command;
    private int left;
    private int top;
    private int y;

    public BaritoneMenu(Baritone baritone) {
        super(Component.literal("Baritone"));
        this.baritone = baritone;
    }

    @Override
    protected void init() {
        this.left = (this.width - WIDTH) / 2;
        this.top = Math.max(16, (this.height - 8 * ROW) / 2);
        this.y = this.top;

        button(0, 4, "Stop", "Stop what Baritone is doing", () -> runAndClose("stop"));
        button(1, 4, isPaused() ? "Resume" : "Pause", "Pause, and carry on later where it left off", () -> runAndClose(isPaused() ? "resume" : "pause"));
        button(2, 4, "Go home", "Walk to the home that you set", () -> runAndClose("home"));
        button(3, 4, "Set home", "Make this spot your home", () -> runAndClose("sethome"));
        nextRow();

        this.destination = box(0, 2, "x y z, or x z");
        button(2, 4, "Go", "Walk to these coordinates", () -> {
            if (!this.destination.getValue().isBlank()) {
                runAndClose("goto " + this.destination.getValue());
            }
        });
        button(3, 4, "Surface", "Get out of a cave", () -> runAndClose("surface"));
        nextRow();

        int i = 0;
        for (String ore : ORES.keySet()) {
            toggle(i % 4, 4, ore, chosenOres.contains(ore), "Include when mining", on -> {
                if (on) {
                    chosenOres.add(ore);
                } else {
                    chosenOres.remove(ore);
                }
            });
            if (++i % 4 == 0) {
                nextRow();
            }
        }

        this.amount = box(0, 4, "Any amount");
        button(1, 4, "Mine", "Mine the ores that are on. With an amount, stop once you carry that many.", () -> {
            if (!chosenOres.isEmpty()) {
                runAndClose("mine " + this.amount.getValue() + " " + oreBlocks());
            }
        });
        button(1, 2, "Play for me", "Mine the ores that are on, and explore, tidy up and rest in between. Only in worlds that you host.", () -> {
            if (!chosenOres.isEmpty()) {
                onClose();
                run("stop");
                baritone.getRoutineProcess().start(new BlockOptionalMetaLookup(oreBlocks().split(" ")));
            }
        });
        nextRow();

        button(0, 4, "Corner 1", "Start selecting an area, from where you stand", () -> runAndClose("sel 1"));
        button(1, 4, "Corner 2", "Finish selecting the area, where you stand", () -> runAndClose("sel 2"));
        final Button[] clear = new Button[1];
        clear[0] = button(2, 4, "Clear area", "Remove every block in the selected area", () -> {
            if (clear[0].getMessage().getString().equals("Sure?")) {
                runAndClose("sel cleararea");
            } else {
                clear[0].setMessage(Component.literal("Sure?"));
            }
        });
        button(3, 4, "Tunnel", "Dig 3 high, 3 wide and 50 long, the way you're facing", () -> runAndClose("tunnel 3 3 50"));
        nextRow();

        setting(0, "Habits", Baritone.settings().playerHabits, "Act more like a person. Only in worlds that you host.");
        setting(1, "Free look", Baritone.settings().freeLook, "Look around yourself while Baritone walks");
        setting(2, "Save tools", Baritone.settings().itemSaver, "Stop using tools just before they break");
        nextRow();

        this.command = box(0, 3, "Any other command, such as help");
        this.command.setWidth(WIDTH - column(4) - GAP);
        button(3, 4, "Run", "Run this command", () -> {
            if (!this.command.getValue().isBlank()) {
                runAndClose(this.command.getValue());
            }
        });
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        final String status = "Baritone: " + (baritone.getRoutineProcess().isActive() ? baritone.getRoutineProcess().displayName0()
                : baritone.getPathingControlManager().mostRecentInControl().map(IBaritoneProcess::displayName0).orElse("Nothing to do"));
        final String fits = this.font.plainSubstrByWidth(status, WIDTH - this.font.width("..."));
        graphics.centeredText(this.font, fits.equals(status) ? status : fits + "...", this.width / 2, this.top - 12, 0xFFFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false; // Baritone carries on while you look
    }

    private static String oreBlocks() {
        return chosenOres.stream().map(ORES::get).collect(Collectors.joining(" "));
    }

    private boolean isPaused() {
        return baritone.getPathingControlManager().mostRecentInControl().filter(process -> process.displayName0().equals("Pause/Resume Commands")).isPresent();
    }

    private void run(String command) {
        baritone.getCommandManager().execute(command);
    }

    private void runAndClose(String command) {
        onClose(); // first, because the command may open a screen of its own
        run(command);
    }

    private static int column(int columns) {
        return (WIDTH - GAP * (columns - 1)) / columns;
    }

    private void nextRow() {
        this.y += ROW;
    }

    private Button button(int column, int columns, String label, String tooltip, Runnable action) {
        final int width = column(columns);
        return addRenderableWidget(Button.builder(Component.literal(label), b -> action.run())
                .bounds(this.left + column * (width + GAP), this.y, width, 20)
                .tooltip(Component.literal(tooltip))
                .build());
    }

    private EditBox box(int column, int columns, String hint) {
        final int width = column(columns);
        final EditBox box = new EditBox(this.font, this.left + column * (width + GAP), this.y, width, 20, Component.literal(hint));
        box.setHint(Component.literal(hint));
        box.setMaxLength(256);
        return addRenderableWidget(box);
    }

    private void toggle(int column, int columns, String label, boolean on, String tooltip, Consumer<Boolean> action) {
        final int width = column(columns);
        addRenderableWidget(CycleButton.onOffBuilder(on)
                .withTooltip(value -> Tooltip.create(Component.literal(tooltip)))
                .create(this.left + column * (width + GAP), this.y, width, 20, Component.literal(label), (button, value) -> action.accept(value)));
    }

    private void setting(int column, String label, Settings.Setting<Boolean> setting, String tooltip) {
        toggle(column, 3, label, setting.value, tooltip, on -> {
            setting.value = on;
            SettingsUtil.save(Baritone.settings());
        });
    }
}

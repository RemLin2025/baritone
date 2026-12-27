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

package baritone.process;

import baritone.Baritone;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.Rotation;
import baritone.behavior.HabitBehavior;
import baritone.behavior.look.Habits;
import baritone.utils.BaritoneProcessHelper;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/**
 * Plays the way a person spends an evening: mines for a while, then explores, tidies the inventory or rests, and goes
 * back to mining. The other processes do the actual work, this decides when to switch.
 */
public final class RoutineProcess extends BaritoneProcessHelper {

    private enum Activity { MINING, EXPLORING, TIDYING, RESTING }

    private final Random random = new Random();
    private BlockOptionalMetaLookup ores;
    private Activity activity;
    private int ticksLeft;
    /**
     * Inventory slots still to click for the move in progress
     */
    private final Deque<Integer> clicks = new ArrayDeque<>();
    private int clickDelay;

    public RoutineProcess(Baritone baritone) {
        super(baritone);
    }

    public void start(BlockOptionalMetaLookup ores) {
        if (!HabitBehavior.isOwnWorld(baritone)) {
            logDirect("Play for me only works in single player and in worlds that you host");
            return;
        }
        this.ores = ores;
        begin(Activity.MINING);
    }

    @Override
    public boolean isActive() {
        return this.ores != null;
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        final boolean done = switch (this.activity) {
            case MINING -> !baritone.getMineProcess().isActive() || isInventoryFull();
            case EXPLORING -> !baritone.getExploreProcess().isActive() || isInventoryFull();
            case TIDYING -> isSafeToCancel && tidy();
            case RESTING -> ctx.player().hurtTime > 0 || ctx.player().isInWater();
        };
        if (done || --this.ticksLeft <= 0) {
            if (this.activity == Activity.TIDYING && isInventoryFull()) {
                logDirect("Inventory is full, stopping");
                onLostControl();
                return null;
            }
            begin(next());
        }
        if (this.activity == Activity.MINING || this.activity == Activity.EXPLORING) {
            return new PathingCommand(null, PathingCommandType.DEFER);
        }
        // keeps the crosshair here, unless something catches their eye
        final Rotation here = ctx.playerRotations();
        baritone.getLookBehavior().updateTarget(here, false);
        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private Activity next() {
        if (isInventoryFull()) {
            return Activity.TIDYING;
        }
        if (this.activity != Activity.MINING) {
            return Activity.MINING;
        }
        final Habits habits = habits();
        final double roll = this.random.nextDouble();
        return roll < habits.restChance ? Activity.RESTING : roll < habits.restChance + habits.tidyChance ? Activity.TIDYING : Activity.EXPLORING;
    }

    private void begin(Activity activity) {
        stopCurrent();
        this.activity = activity;
        final double minutes = switch (activity) {
            case MINING -> habits().miningMinutes;
            case EXPLORING -> 1.5;
            case TIDYING -> 1;
            case RESTING -> 0.5;
        };
        this.ticksLeft = Habits.vary(minutes * 60 * 20, this.random);
        if (activity == Activity.MINING) {
            baritone.getMineProcess().mine(0, this.ores);
        } else if (activity == Activity.EXPLORING) {
            baritone.getExploreProcess().explore(ctx.playerFeet().x, ctx.playerFeet().z);
        }
        logDirect("Now " + activity.name().toLowerCase(Locale.ROOT));
    }

    private void stopCurrent() {
        if (this.activity == Activity.MINING) {
            baritone.getMineProcess().onLostControl();
        } else if (this.activity == Activity.EXPLORING) {
            baritone.getExploreProcess().onLostControl();
        } else if (this.activity == Activity.TIDYING) {
            while (!this.clicks.isEmpty()) {
                click(); // don't leave an item on the cursor
            }
        }
        this.activity = null;
    }

    private Habits habits() {
        // the routine still needs a rhythm when the other habits are turned off
        return baritone.getHabitBehavior().habits().orElseGet(() -> new Habits(0));
    }

    private boolean isInventoryFull() {
        return ctx.player().getInventory().getFreeSlot() == -1;
    }

    /**
     * Stacks and sorts everything outside the hotbar, one click at a time
     *
     * @return Whether there's nothing left to do
     */
    private boolean tidy() {
        if (ctx.player().containerMenu != ctx.player().inventoryMenu) {
            return true; // the user opened something
        }
        if (this.clickDelay-- > 0) {
            return false;
        }
        if (this.clicks.isEmpty() && (!ctx.player().inventoryMenu.getCarried().isEmpty() || !planMove())) {
            return true;
        }
        click();
        this.clickDelay = Habits.vary(habits().reaction * 2, this.random);
        return false;
    }

    private void click() {
        // slots 9 to 35 have the same number in the inventory and in its menu
        ctx.playerController().windowClick(ctx.player().inventoryMenu.containerId, this.clicks.poll(), 0, ContainerInput.PICKUP, ctx.player());
    }

    private boolean planMove() {
        final NonNullList<ItemStack> items = ctx.player().getInventory().getNonEquipmentItems();
        for (int to = 9; to < 36; to++) {
            for (int from = to + 1; from < 36; from++) {
                final ItemStack a = items.get(to);
                final ItemStack b = items.get(from);
                if (!a.isEmpty() && a.getCount() < a.getMaxStackSize() && b.getCount() < b.getMaxStackSize() && ItemStack.isSameItemSameComponents(a, b)) {
                    this.clicks.addAll(List.of(from, to, from)); // the last click puts back what didn't fit
                    return true;
                }
            }
        }
        for (int to = 9; to < 36; to++) {
            int first = to;
            for (int from = to + 1; from < 36; from++) {
                if (sortKey(items.get(from)).compareTo(sortKey(items.get(first))) < 0) {
                    first = from;
                }
            }
            if (first != to) {
                this.clicks.addAll(List.of(first, to, first));
                return true;
            }
        }
        return false;
    }

    private static String sortKey(ItemStack stack) {
        return stack.isEmpty() ? "~" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(); // ~ sorts after every letter
    }

    @Override
    public boolean isTemporary() {
        return true; // so that it can hand over to mining and exploring without ending
    }

    @Override
    public double priority() {
        return DEFAULT_PRIORITY + 0.5; // above what it hands over to, below the pause command
    }

    @Override
    public void onLostControl() {
        stopCurrent();
        this.ores = null;
    }

    @Override
    public String displayName0() {
        return "Playing, now " + (this.activity == null ? "stopped" : this.activity.name().toLowerCase(Locale.ROOT));
    }
}

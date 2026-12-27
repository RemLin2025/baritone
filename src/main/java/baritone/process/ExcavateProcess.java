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
import baritone.api.pathing.goals.*;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.*;
import baritone.api.utils.input.Input;
import baritone.behavior.HabitBehavior;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.BaritoneProcessHelper;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Predicate;

/**
 * Mines everything up to 3 blocks away, except for the floor, then takes a few steps forward and does it again. Made to
 * mine as many blocks as possible, so it turns as little as possible and skips what takes long. Leaves the tunnel to mine
 * whole veins of what the user is after.
 */
public final class ExcavateProcess extends BaritoneProcessHelper {

    private static final int RADIUS = 3;
    private static final int STEP = 2;
    private static final int MAX_VEIN = 200; // more than that is what the ground is made of
    private static final int MAX_BREAK_TICKS = 160; // more than stone by hand, like obsidian
    private static final int MAX_FAILURES = 4;
    private static final int LOOT_TICKS = 40;
    private static final double LOOT_RANGE = 10;

    private enum Errand { VEIN, LOOT, STATION }

    private Direction direction; // null when inactive
    private BlockOptionalMetaLookup ores;
    private BlockPos station;
    private Errand errand;
    private int failures;

    private final Set<BlockPos> vein = new LinkedHashSet<>();
    private final Set<BlockPos> notVein = new HashSet<>();
    private final Set<BlockPos> skipped = new HashSet<>();
    private final Set<Integer> skippedLoot = new HashSet<>();
    private int lootTicks;

    private BlockPos target;
    private int targetTicks; // left to break it

    public ExcavateProcess(Baritone baritone) {
        super(baritone);
    }

    /**
     * @param ores What to follow into the walls. May be empty.
     */
    public void excavate(BlockOptionalMetaLookup ores) {
        onLostControl();
        if (!Baritone.settings().allowBreak.value) {
            logDirect("Unable to dig when allowBreak is false");
            return;
        }
        this.ores = ores;
        this.direction = ctx.player().getDirection();
        this.station = ctx.player().blockPosition();
    }

    @Override
    public boolean isActive() {
        return this.direction != null;
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        baritone.getInputOverrideHandler().clearAllKeys();
        if (ctx.player().getInventory().getFreeSlot() == -1) {
            return stop("Inventory is full, stopping");
        }
        if (calcFailed && !giveUpErrand()) {
            return stop("Unable to get any further, stopping");
        }
        if (!isSafeToCancel || !ctx.player().onGround()) {
            return walk();
        }
        final CalculationContext context = new CalculationContext(baritone);
        if (this.target != null && (!wanted(context, this.target) || --this.targetTicks <= 0)) {
            if (this.targetTicks <= 0) {
                this.skipped.add(this.target); // the server doesn't let us, or something is in the way
            }
            this.target = null;
        }
        if (this.target == null) {
            findVeins(context);
            this.target = choose(context, this.vein).orElse(null);
            if (this.target == null && this.vein.isEmpty() && loot().isEmpty() && atStation()) {
                this.target = choose(context, box()).orElse(null);
                if (this.target == null) {
                    this.station = this.station.relative(this.direction, STEP);
                    this.failures = 0;
                }
            }
            aimAt(context, this.target);
        }
        if (this.target != null) {
            // while turning, take what's in the way
            ctx.getSelectedBlock().filter(pos -> !pos.equals(this.target) && isInBox(pos) && wanted(context, pos)).ifPresent(pos -> aimAt(context, pos));
        }
        if (this.target != null) {
            final Optional<Rotation> aim = RotationUtils.reachable(ctx, this.target);
            if (aim.isPresent()) {
                mine(aim.get());
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            this.target = null; // something fell in front of it, or we got pushed
        }
        return walk();
    }

    private void aimAt(CalculationContext context, BlockPos pos) {
        this.target = pos;
        this.targetTicks = pos == null ? 0 : 3 * (int) breakTicks(context, pos) + 60;
    }

    private void mine(Rotation aim) {
        baritone.getLookBehavior().updateTarget(aim, true);
        if (HabitBehavior.isOwnWorld(baritone)) { // elsewhere we mine at the speed that the game allows
            baritone.getInputOverrideHandler().getBlockBreakHelper().shortenDelay();
        }
        MovementHelper.switchToBestToolFor(ctx, ctx.world().getBlockState(this.target));
        if (ctx.isLookingAt(this.target) || ctx.playerRotations().isReallyCloseTo(aim)) {
            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true);
        }
    }

    private PathingCommand walk() {
        final Goal goal;
        final Optional<ItemEntity> loot = loot();
        if (!this.vein.isEmpty()) {
            this.errand = Errand.VEIN;
            // the path mines its way in. as soon as something is in reach we stand still again
            goal = new GoalComposite(this.vein.stream().map(GoalTwoBlocks::new).toArray(Goal[]::new));
        } else if (loot.isPresent()) {
            this.errand = Errand.LOOT;
            goal = new GoalNear(loot.get().blockPosition(), 1);
            if (goal.isInGoal(ctx.playerFeet()) && ++this.lootTicks > LOOT_TICKS) {
                giveUpErrand();
            }
        } else {
            this.errand = Errand.STATION;
            goal = new GoalBlock(this.station);
        }
        return new PathingCommand(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
    }

    /**
     * @return Whether there's something else to do
     */
    private boolean giveUpErrand() {
        if (this.errand == Errand.VEIN) {
            this.skipped.addAll(this.vein);
            this.vein.clear();
        } else if (this.errand == Errand.LOOT) {
            loot().ifPresent(item -> this.skippedLoot.add(item.getId()));
            this.lootTicks = 0;
        } else {
            this.station = this.station.relative(this.direction); // maybe there's a way to the next spot
            return ++this.failures <= MAX_FAILURES;
        }
        return true;
    }

    private boolean atStation() {
        return ctx.playerFeet().equals(this.station);
    }

    /**
     * What dropped from the ores. The rest gets picked up on the way, or not.
     */
    private Optional<ItemEntity> loot() {
        ItemEntity closest = null;
        for (Entity entity : ((ClientLevel) ctx.world()).entitiesForRendering()) {
            if (entity instanceof ItemEntity item && this.ores.has(item.getItem()) && !this.skippedLoot.contains(item.getId())
                    && item.distanceTo(ctx.player()) < (closest == null ? LOOT_RANGE : closest.distanceTo(ctx.player()))) {
                closest = item;
            }
        }
        return Optional.ofNullable(closest);
    }

    private boolean isInBox(BlockPos pos) {
        final BlockPos from = pos.subtract(ctx.playerFeet());
        final int ahead = from.getX() * this.direction.getStepX() + from.getZ() * this.direction.getStepZ();
        // not much behind us, to move on sooner. what we just walked past is there.
        return from.getY() >= 0 && from.getY() <= RADIUS && Math.abs(from.getX()) <= RADIUS && Math.abs(from.getZ()) <= RADIUS && ahead >= -1;
    }

    private List<BlockPos> box() {
        return around(0).stream().filter(this::isInBox).toList();
    }

    /**
     * @param below How far under the feet to start
     */
    private List<BlockPos> around(int below) {
        final int reach = (int) Math.ceil(ctx.playerController().getBlockReachDistance());
        final BlockPos feet = ctx.playerFeet();
        final List<BlockPos> around = new ArrayList<>();
        // up to a block higher than from the feet, because reach is from the eyes
        BlockPos.betweenClosed(feet.offset(-reach, -below, -reach), feet.offset(reach, reach + 1, reach)).forEach(pos -> around.add(pos.immutable()));
        return around;
    }

    /**
     * @return The next one to mine from here: the one that we have to turn the least for
     */
    private Optional<BlockPos> choose(CalculationContext context, Collection<BlockPos> candidates) {
        final BlockPos feet = ctx.playerFeet();
        final Vec3 eyes = ctx.playerHead();
        final Vec3 look = RotationUtils.calcLookDirectionFromRotation(ctx.playerRotations());
        final double reach = ctx.playerController().getBlockReachDistance() + 1;
        return candidates.stream()
                .filter(pos -> pos.distToCenterSqr(eyes) < reach * reach && !pos.equals(feet.below()) && isExposed(context, pos) && wanted(context, pos))
                .sorted(Comparator.comparingDouble((BlockPos pos) -> pos.equals(feet) || pos.equals(feet.above()) ? -1 // it fell on us
                        : 1 - Vec3.atCenterOf(pos).subtract(eyes).normalize().dot(look)))
                .filter(pos -> RotationUtils.reachable(ctx, pos).isPresent())
                .findFirst();
    }

    private boolean wanted(CalculationContext context, BlockPos pos) {
        final BlockState state = context.bsi.get0(pos);
        if (state.isAir() || state.getBlock() instanceof LiquidBlock || this.skipped.contains(pos)) {
            return false;
        }
        // not someone's chests and furnaces
        if (!this.ores.has(state) && (state.hasBlockEntity() || Baritone.settings().blocksToAvoidBreaking.value.contains(state.getBlock()))) {
            return false;
        }
        return breakTicks(context, pos) < MAX_BREAK_TICKS; // infinite next to lava and water
    }

    private static boolean isExposed(CalculationContext context, BlockPos pos) {
        return Arrays.stream(Direction.values()).anyMatch(side -> MovementHelper.isTransparent(context.bsi.get0(pos.relative(side)).getBlock()));
    }

    private static double breakTicks(CalculationContext context, BlockPos pos) {
        return MovementHelper.getMiningDurationTicks(context, pos.getX(), pos.getY(), pos.getZ(), context.bsi.get0(pos), false);
    }

    private void findVeins(CalculationContext context) {
        this.vein.removeIf(pos -> !this.ores.has(context.bsi.get0(pos)) || !wanted(context, pos));
        for (BlockPos pos : around(3)) { // the floor stays, but not the ore in it
            if (!this.ores.has(context.bsi.get0(pos)) || this.vein.contains(pos) || this.notVein.contains(pos) || !wanted(context, pos)
                    || !isExposed(context, pos)) {
                continue; // nothing we can see
            }
            final Set<BlockPos> found = connected(pos, near -> this.ores.has(context.bsi.get0(near)), MAX_VEIN);
            if (found.size() >= MAX_VEIN) {
                this.notVein.addAll(found);
            } else {
                found.stream().filter(near -> wanted(context, near)).forEach(this.vein::add);
            }
        }
    }

    /**
     * @return Everything that touches the start, corners included, but no more than the limit
     */
    static Set<BlockPos> connected(BlockPos start, Predicate<BlockPos> same, int limit) {
        final Set<BlockPos> found = new LinkedHashSet<>(List.of(start));
        final Deque<BlockPos> open = new ArrayDeque<>(found);
        while (!open.isEmpty()) {
            final BlockPos pos = open.poll();
            for (BlockPos near : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
                if (found.size() >= limit) {
                    return found;
                }
                if (!found.contains(near) && same.test(near)) {
                    found.add(near.immutable());
                    open.add(near.immutable());
                }
            }
        }
        return found;
    }

    private PathingCommand stop(String reason) {
        logDirect(reason);
        onLostControl();
        return null;
    }

    @Override
    public void onLostControl() {
        this.direction = null;
        this.ores = null;
        this.errand = null;
        this.target = null;
        this.failures = 0;
        this.lootTicks = 0;
        this.vein.clear();
        this.notVein.clear();
        this.skipped.clear();
        this.skippedLoot.clear();
    }

    @Override
    public String displayName0() {
        return this.vein.isEmpty() ? "Mining everything around" : "Mining a vein";
    }
}

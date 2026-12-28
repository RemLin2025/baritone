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
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.behavior.HabitBehavior;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.BaritoneProcessHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.stream.IntStream;

/**
 * Mines everything up to 3 blocks away, except for the floor and starting with what's right around the player, then takes
 * a few steps forward and does it again. Made to mine as many blocks as possible, so it doesn't care what they are, turns
 * as little as possible and skips what takes long.
 */
public final class ExcavateProcess extends BaritoneProcessHelper {

    private static final int RADIUS = 3;
    private static final int STEP = 2;
    private static final int MAX_BREAK_TICKS = 160; // more than stone by hand, like obsidian
    private static final int MAX_FAILURES = 4;

    private Direction direction; // null when inactive
    private BlockPos station;
    private int failures; // to get to the next station
    private int turns; // since we last found something to mine

    private final Set<BlockPos> skipped = new HashSet<>();
    private BlockPos target;
    private int targetTicks; // left to break it

    public ExcavateProcess(Baritone baritone) {
        super(baritone);
    }

    public void excavate() {
        onLostControl();
        if (!Baritone.settings().allowBreak.value) {
            logDirect("Unable to dig when allowBreak is false");
            return;
        }
        this.direction = ctx.player().getDirection();
        this.station = ctx.playerFeet();
    }

    @Override
    public boolean isActive() {
        return this.direction != null;
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        baritone.getInputOverrideHandler().clearAllKeys();
        if (calcFailed && !tryElsewhere()) {
            logDirect("Nothing left to mine around here, stopping");
            onLostControl();
            return null;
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
        if (this.target == null && atStation()) {
            aimAt(context, choose(context));
            if (this.target == null) {
                this.station = ctx.playerFeet().relative(this.direction, STEP);
                this.failures = 0;
            } else {
                this.turns = 0;
            }
        }
        if (this.target != null) {
            // while turning, take what's in the way
            ctx.getSelectedBlock().filter(pos -> !pos.equals(this.target) && isInBox(pos) && wanted(context, pos)
                    && (isClose(pos) || !isClose(this.target))).ifPresent(pos -> aimAt(context, pos.immutable()));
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
        // when there's no way to the exact spot, maybe the ground goes up or down there
        final Goal goal = this.failures == 0 ? new GoalBlock(this.station) : new GoalComposite(IntStream.rangeClosed(-RADIUS, RADIUS)
                .mapToObj(up -> new GoalBlock(this.station.above(up))).toArray(Goal[]::new));
        return new PathingCommand(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
    }

    /**
     * @return Whether there is somewhere else to try: the same spot at another height, further ahead, or another way
     */
    private boolean tryElsewhere() {
        if (++this.failures > MAX_FAILURES) {
            if (++this.turns >= 4) {
                return false;
            }
            this.failures = 0;
            this.direction = this.direction.getClockWise();
            this.station = ctx.playerFeet().relative(this.direction, STEP);
        } else if (this.failures > 1) {
            this.station = this.station.relative(this.direction);
        }
        return true;
    }

    private boolean atStation() {
        return ctx.playerFeet().getX() == this.station.getX() && ctx.playerFeet().getZ() == this.station.getZ();
    }

    /**
     * @return Whether it's in the 3x3 around us, which comes first
     */
    private boolean isClose(BlockPos pos) {
        final BlockPos from = pos.subtract(ctx.playerFeet());
        return Math.abs(from.getX()) <= 1 && Math.abs(from.getZ()) <= 1 && from.getY() <= 2;
    }

    private boolean isInBox(BlockPos pos) {
        final BlockPos from = pos.subtract(ctx.playerFeet());
        final int ahead = from.getX() * this.direction.getStepX() + from.getZ() * this.direction.getStepZ();
        // not much behind us, to move on sooner. what we just walked past is there.
        return from.getY() >= 0 && from.getY() <= RADIUS && Math.abs(from.getX()) <= RADIUS && Math.abs(from.getZ()) <= RADIUS && ahead >= -1;
    }

    /**
     * @return The next one to mine from here, or null: the closest ones first, and then what we have to turn the least for
     */
    private BlockPos choose(CalculationContext context) {
        final BlockPos feet = ctx.playerFeet();
        final Vec3 eyes = ctx.playerHead();
        final Vec3 look = RotationUtils.calcLookDirectionFromRotation(ctx.playerRotations());
        final List<BlockPos> candidates = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-RADIUS, 0, -RADIUS), feet.offset(RADIUS, RADIUS, RADIUS))) {
            if (isInBox(pos) && isExposed(context, pos) && wanted(context, pos)) {
                candidates.add(pos.immutable());
            }
        }
        return candidates.stream()
                .sorted(Comparator.comparingDouble((BlockPos pos) -> pos.equals(feet) || pos.equals(feet.above()) ? -1 // it fell on us
                        : (isClose(pos) ? 0 : 2) + 1 - Vec3.atCenterOf(pos).subtract(eyes).normalize().dot(look)))
                .filter(pos -> RotationUtils.reachable(ctx, pos).isPresent())
                .findFirst().orElse(null);
    }

    private boolean wanted(CalculationContext context, BlockPos pos) {
        // gravel above it comes down too, and may be what holds back lava
        for (BlockPos up = pos.above(); context.bsi.get0(up).getBlock() instanceof FallingBlock; up = up.above()) {
            if (breakTicks(context, up) >= MAX_BREAK_TICKS) {
                return false;
            }
        }
        final BlockState state = context.bsi.get0(pos);
        return !state.isAir() && !(state.getBlock() instanceof LiquidBlock) && !this.skipped.contains(pos)
                && !state.hasBlockEntity() && !Baritone.settings().blocksToAvoidBreaking.value.contains(state.getBlock()) // not someone's chests
                && breakTicks(context, pos) < MAX_BREAK_TICKS; // infinite next to lava and water
    }

    private static boolean isExposed(CalculationContext context, BlockPos pos) {
        return Arrays.stream(Direction.values()).anyMatch(side -> MovementHelper.isTransparent(context.bsi.get0(pos.relative(side)).getBlock()));
    }

    private static double breakTicks(CalculationContext context, BlockPos pos) {
        return MovementHelper.getMiningDurationTicks(context, pos.getX(), pos.getY(), pos.getZ(), context.bsi.get0(pos), false);
    }

    @Override
    public void onLostControl() {
        this.direction = null;
        this.target = null;
        this.failures = 0;
        this.turns = 0;
        this.skipped.clear();
    }

    @Override
    public String displayName0() {
        return "Mining everything around";
    }
}

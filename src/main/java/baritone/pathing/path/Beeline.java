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

package baritone.pathing.path;

import baritone.Baritone;
import baritone.api.Settings;
import baritone.api.pathing.calc.IPath;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.Rotation;
import baritone.api.utils.input.Input;
import baritone.behavior.look.Hand;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.BlockStateInterface;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static baritone.pathing.precompute.Ternary.YES;

/**
 * Paths only go in 8 directions. Where the ground is open, this runs straight to the furthest place on the path that it
 * can, at whatever angle that is, and jumps along the way.
 *
 * @see Settings#straightLines
 * @see Settings#sprintJumping
 */
public final class Beeline {

    static final int NONE = Integer.MIN_VALUE;
    // the player is 0.3 to each side. new lines keep some distance, so that drifting a little doesn't end them
    private static final double HITBOX = 0.3, ROOM = 0.4, WIDE = 1.2;
    private static final double STEP = 0.25;
    private static final double JUMP_LENGTH = 6; // with the slide after landing
    private static final double STEP_UP_DISTANCE = 1.6; // far enough to be a block up when we get there
    private static final double CHECK_AHEAD = 24; // each tick. the rest gets checked by the time we're there
    private static final int MAX_AIR_TICKS = 40, STUCK_TICKS = 30, GIVE_UP_TICKS = 100;

    interface Ground {

        /**
         * @return Where the feet would be when walking into this column from height y, at most a block higher or lower,
         * or {@link #NONE}
         */
        int floor(int x, int z, int y);
    }

    /**
     * @param reached How far it can be walked
     * @param y       The height there
     * @param stepUp  How far it is to the first place higher than the start
     * @param lowest  The lowest place on the way
     */
    record Scan(double reached, int y, double stepUp, int lowest) {}

    private final Baritone baritone;
    private final IPlayerContext ctx;
    private BetterBlockPos target; // not an index, because splicing moves those
    private BetterBlockPos lookedFrom;
    private IPath lookedAt;
    private int ticks;
    private int airTicks;
    private Vec3 movedTo = Vec3.ZERO;
    private int movedTick;
    private int giveUpUntil;
    private int jumpFrom;
    private float steer; // degrees off the straight line

    public Beeline(Baritone baritone) {
        this.baritone = baritone;
        this.ctx = baritone.getPlayerContext();
    }

    boolean isRunning() {
        return this.target != null;
    }

    /**
     * Decides whether to run in a straight line this tick, and does it
     *
     * @return The new position on the path
     */
    int tick(IPath path, int position, boolean canSprint) {
        this.ticks++;
        final List<BetterBlockPos> positions = path.positions();
        int targetIndex = this.target == null ? -1 : positions.indexOf(this.target);
        // a path that avoids mobs isn't the shortest on purpose
        final boolean allowed = Baritone.settings().straightLines.value && !Baritone.settings().avoidance.value && this.ticks >= this.giveUpUntil
                && !ctx.player().isInWater() && !ctx.player().isInLava() && !ctx.player().onClimbable();
        if (!allowed || targetIndex < position) {
            this.target = null;
        }
        if (!ctx.player().onGround()) {
            if (++this.airTicks > MAX_AIR_TICKS) {
                this.target = null;
            }
            if (this.target != null) {
                run(canSprint, false);
            }
            return position;
        }
        if (this.airTicks > 0) {
            this.jumpFrom = this.ticks + baritone.getHabitBehavior().jumpDelay();
        }
        this.airTicks = 0;
        if (this.target != null) {
            position = nearest(positions, position, targetIndex);
        }
        if (!allowed || Math.abs(ctx.player().getY() - ctx.playerFeet().y) > 1e-3) {
            this.target = null;
            return position;
        }

        final BlockStateInterface bsi = new BlockStateInterface(ctx);
        final Ground ground = (x, z, y) -> floor(bsi, x, z, y);
        if (this.target != null && !clear(ground, this.target, HITBOX, CHECK_AHEAD)) {
            this.target = null;
            this.lookedFrom = null;
        }
        if (!ctx.playerFeet().equals(this.lookedFrom) || path != this.lookedAt) {
            this.lookedFrom = ctx.playerFeet();
            this.lookedAt = path;
            for (int i = positions.size() - 1; i > (this.target == null ? position + 1 : targetIndex); i--) {
                if (clear(ground, positions.get(i), ROOM, Double.POSITIVE_INFINITY)) {
                    this.target = positions.get(i);
                    break;
                }
            }
        }
        if (this.target == null) {
            return position;
        }
        if (ctx.playerFeet().equals(this.target)) {
            this.target = null;
            return positions.indexOf(ctx.playerFeet());
        }
        final double left = distance(this.target);
        if (this.movedTo.distanceToSqr(ctx.player().position()) > 0.25) {
            this.movedTo = ctx.player().position();
            this.movedTick = this.ticks;
        } else if (this.ticks - this.movedTick > STUCK_TICKS) {
            this.target = null;
            this.giveUpUntil = this.ticks + GIVE_UP_TICKS; // the path itself knows the way
            return position;
        }
        final Scan ahead = scan(ground, this.target, HITBOX, JUMP_LENGTH);
        final boolean stepUp = ahead.stepUp < STEP_UP_DISTANCE || ctx.player().horizontalCollision;
        // a fall of 3 doesn't hurt, and a jump adds a little over 1 to it
        final boolean forSpeed = Baritone.settings().sprintJumping.value && this.ticks >= this.jumpFrom && canSprint && ctx.player().isSprinting()
                && left > JUMP_LENGTH && ahead.lowest >= ctx.playerFeet().y - 1;
        // nobody runs in a perfect line, but only where there's room for it on both sides
        this.steer = left > JUMP_LENGTH && scan(ground, this.target, WIDE, JUMP_LENGTH).reached >= JUMP_LENGTH
                ? baritone.getHabitBehavior().hand().map(Hand::steer).orElse(0f) : 0;
        run(canSprint, stepUp || forSpeed);
        return position;
    }

    private void run(boolean canSprint, boolean jump) {
        baritone.getInputOverrideHandler().clearAllKeys();
        final double dx = this.target.x + 0.5 - ctx.player().getX();
        final double dz = this.target.z + 0.5 - ctx.player().getZ();
        baritone.getLookBehavior().updateTarget(new Rotation((float) Math.toDegrees(Math.atan2(dz, dx)) - 90 + this.steer, ctx.playerRotations().getPitch()), false);
        baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, true);
        baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, jump);
        if (!canSprint) {
            ctx.player().setSprinting(false);
        }
    }

    private int nearest(List<BetterBlockPos> positions, int from, int to) {
        int best = from;
        for (int i = from; i <= to; i++) {
            if (distance(positions.get(i)) < distance(positions.get(best))) {
                best = i;
            }
        }
        return best;
    }

    private double distance(BetterBlockPos pos) {
        return Math.hypot(pos.x + 0.5 - ctx.player().getX(), pos.z + 0.5 - ctx.player().getZ());
    }

    private Scan scan(Ground ground, BetterBlockPos to, double halfWidth, double limit) {
        final Vec3 from = ctx.player().position();
        return scan(ground, from.x, from.z, ctx.playerFeet().y, to.x + 0.5, to.z + 0.5, halfWidth, limit);
    }

    private boolean clear(Ground ground, BetterBlockPos to, double halfWidth, double limit) {
        final Scan scan = scan(ground, to, halfWidth, limit);
        final double distance = distance(to);
        return scan.reached >= Math.min(distance, limit) && (limit < distance || scan.y == to.y);
    }

    /**
     * Follows the ground in a straight line, looking at everything that a player of this width would touch
     */
    static Scan scan(Ground ground, double fromX, double fromZ, int fromY, double toX, double toZ, double halfWidth, double limit) {
        final double distance = Math.hypot(toX - fromX, toZ - fromZ);
        final double end = Math.min(distance, limit);
        int y = fromY;
        int lowest = fromY;
        double stepUp = Double.POSITIVE_INFINITY;
        for (int i = 0; ; i++) {
            final double s = Math.min(i * STEP, end);
            final double x = fromX + (distance == 0 ? 0 : (toX - fromX) * s / distance);
            final double z = fromZ + (distance == 0 ? 0 : (toZ - fromZ) * s / distance);
            final int middle = ground.floor((int) Math.floor(x), (int) Math.floor(z), y);
            if (middle == NONE) {
                return new Scan(s, y, stepUp, lowest);
            }
            for (int cellX = (int) Math.floor(x - halfWidth); cellX <= Math.floor(x + halfWidth); cellX++) {
                for (int cellZ = (int) Math.floor(z - halfWidth); cellZ <= Math.floor(z + halfWidth); cellZ++) {
                    final int floor = ground.floor(cellX, cellZ, middle);
                    if (floor == NONE) {
                        return new Scan(s, y, stepUp, lowest);
                    }
                    lowest = Math.min(lowest, floor);
                    if (floor > fromY) {
                        stepUp = Math.min(stepUp, s);
                    }
                }
            }
            y = middle;
            if (s >= end) {
                return new Scan(end, y, stepUp, lowest);
            }
        }
    }

    private int floor(BlockStateInterface bsi, int x, int z, int y) {
        for (int yy = y + 2; yy >= y - 2; yy--) { // open ground has 3 blocks of air, to have room to jump
            final BlockState state = bsi.get0(x, yy, z);
            if (MovementHelper.fullyPassableBlockState(state) == YES) {
                if (MovementHelper.avoidWalkingInto(state) || !MovementHelper.canWalkThrough(bsi, x, yy, z, state)) {
                    return NONE;
                }
                continue;
            }
            return yy <= y && SprintJump.solidFloor(ctx, new BlockPos(x, yy, z), state) ? yy + 1 : NONE;
        }
        return NONE;
    }
}

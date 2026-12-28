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


package baritone.behavior.look;

import baritone.api.utils.IPlayerContext;
import baritone.api.utils.RayTraceUtils;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.Random;

/**
 * Aims like a hand on a mouse: somewhere on the block instead of at its middle, at a different pace and on a different curve
 * each time, sometimes stopping short or going a little too far first, and never quite still.
 */
public final class Hand {

    private static final int EXACT_AFTER = 20; // ticks on the same block, in case something waits for the exact angle
    private static final float NEW_TURN = 15; // degrees

    private final IPlayerContext ctx;
    private final Random random;
    private int ticks;

    private Rotation wanted;
    private double pace = 1;
    private double pitchPace = 1;
    private float tooFar;
    private int tooFarUntil;

    private BlockHitResult spot;
    private int spotSince;

    public Hand(IPlayerContext ctx, Random random) {
        this.ctx = ctx;
        this.random = random;
        this.ticks = random.nextInt(10000);
    }

    /**
     * @return How much slower than usual this turn is
     */
    public double pace() {
        return this.pace;
    }

    public double pitchPace() {
        return this.pitchPace;
    }

    /**
     * Called every tick while the camera is turning toward something
     */
    public Rotation aim(Rotation to, boolean block, boolean anyPitch) {
        this.ticks++;
        final Rotation now = ctx.playerRotations();
        if (this.wanted == null || Math.abs(Mth.wrapDegrees(to.getYaw() - this.wanted.getYaw())) + Math.abs(to.getPitch() - this.wanted.getPitch()) > NEW_TURN) {
            this.pace = between(0.7, 1.5);
            this.pitchPace = this.pace * between(0.7, 1.4); // so that it doesn't go in a straight line
            final float turn = Mth.wrapDegrees(to.getYaw() - now.getYaw());
            this.tooFar = Math.abs(turn) > 25 && this.random.nextInt(3) > 0 ? turn * (float) between(-0.15, 0.1) : 0; // or not far enough
            this.tooFarUntil = this.ticks + Habits.vary(8, this.random);
        }
        this.wanted = to;
        if (block) {
            return onBlock(to, now);
        }
        this.spot = null;
        final float yaw = to.getYaw() + 3 * (float) wander(this.ticks) + (this.ticks < this.tooFarUntil ? this.tooFar : 0);
        final float pitch = (anyPitch ? 5 : to.getPitch()) + (anyPitch ? 6 : 1.5f) * (float) wander(this.ticks + 5000);
        return new Rotation(yaw, pitch).clamp();
    }

    private Rotation onBlock(Rotation to, Rotation now) {
        if (!(trace(to) instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            this.spot = null;
            return to;
        }
        // once the crosshair is on the block, most callers are happy with wherever it is
        final boolean anywhere = to.isReallyCloseTo(now);
        if (this.spot == null || !isSame(this.spot, hit, anywhere)) {
            this.spot = hit;
            this.spotSince = this.ticks;
            for (double spread = 10; spread > 1; spread /= 1.6) {
                final Rotation near = new Rotation(to.getYaw() + (float) (this.random.nextGaussian() * spread), to.getPitch() + (float) (this.random.nextGaussian() * spread)).clamp();
                if (trace(near) instanceof BlockHitResult other && isSame(other, hit, false) && !isNearEdge(other)) {
                    this.spot = other;
                    break;
                }
            }
        }
        if (anywhere) {
            this.pitchPace = this.pace; // straight to the spot from here, a curve could leave the block again
        }
        if (this.ticks - this.spotSince > EXACT_AFTER) {
            return to;
        }
        final Vec3 at = this.spot.getLocation().subtract(Vec3.atLowerCornerOf(this.spot.getDirection().getUnitVec3i()).scale(0.01)); // not right on its surface
        final Rotation aim = RotationUtils.calcRotationFromVec3d(ctx.playerHead(), at, now);
        return trace(aim) instanceof BlockHitResult other && isSame(other, hit, anywhere) ? aim : to;
    }

    private HitResult trace(Rotation rotation) {
        return RayTraceUtils.rayTraceTowards(ctx.player(), rotation, ctx.playerController().getBlockReachDistance());
    }

    private static boolean isSame(BlockHitResult a, BlockHitResult b, boolean anySide) {
        return a.getType() == HitResult.Type.BLOCK && a.getBlockPos().equals(b.getBlockPos()) && (anySide || a.getDirection() == b.getDirection());
    }

    private static boolean isNearEdge(BlockHitResult hit) {
        final Vec3 at = hit.getLocation().subtract(Vec3.atLowerCornerOf(hit.getBlockPos()));
        return Arrays.stream(Direction.Axis.values()).filter(axis -> axis != hit.getDirection().getAxis())
                .anyMatch(axis -> Math.abs(at.get(axis) - 0.5) > 0.3);
    }

    private double between(double min, double max) {
        return min + this.random.nextDouble() * (max - min);
    }

    /**
     * @return How far to steer off a straight line, in degrees
     */
    public float steer() {
        return 5 * (float) wander(this.ticks + 9000);
    }

    /**
     * @return From -1 to 1, drifting slowly without repeating
     */
    static double wander(int ticks) {
        return 0.6 * Math.sin(ticks / 23.0) + 0.4 * Math.sin(ticks / 9.1);
    }
}

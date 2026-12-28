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

import baritone.api.utils.Helper;
import baritone.api.utils.IPlayerContext;
import baritone.cache.UnbreakableBlocks;
import baritone.cache.WorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Notices blocks that don't break: the server puts them or something else back, or they take much longer than they should.
 */
final class BreakWatcher {

    private static final int COMES_BACK_WITHIN = 100; // ticks. some servers take a moment. much later it's a mine that refills, which is fine to mine again
    private static final int NO_PROGRESS = 20; // ticks

    private record Broken(Block block, int tick) {}

    private final IPlayerContext ctx;
    private final Map<BlockPos, Broken> broken = new HashMap<>();
    private Level level;
    private int ticks;

    private BlockPos hitting;
    private Block block;
    private int hits;
    private float progress; // 1 is when it should break

    BreakWatcher(IPlayerContext ctx) {
        this.ctx = ctx;
    }

    /**
     * @param before What was there before this tick's hit
     * @param pos    What we hit this tick, or null
     */
    void tick(BlockPos pos, BlockState before) {
        this.ticks++;
        if (this.level != ctx.world()) {
            this.level = ctx.world();
            this.broken.clear();
            this.hitting = null;
        }
        if (this.level == null || !(ctx.worldData() instanceof WorldData data)) {
            return;
        }
        final UnbreakableBlocks unbreakable = data.unbreakable;
        final Iterator<Map.Entry<BlockPos, Broken>> each = this.broken.entrySet().iterator();
        while (each.hasNext()) {
            final Map.Entry<BlockPos, Broken> entry = each.next();
            final Block was = entry.getValue().block;
            if (isBack(entry.getKey(), was)) {
                each.remove();
                if (isMadeByLava(entry.getKey())) {
                    continue;
                }
                final boolean first = !unbreakable.isInARow();
                if (unbreakable.cameBack(entry.getKey(), near -> is(near, was)) && first) {
                    tell(entry.getKey(), was);
                }
            } else if (this.ticks - entry.getValue().tick > COMES_BACK_WITHIN) {
                each.remove();
                unbreakable.broke();
            }
        }
        if (pos == null) {
            this.hitting = null; // letting go means starting over
            return;
        }
        if (!pos.equals(this.hitting) || before.getBlock() != this.block) {
            this.hitting = pos;
            this.block = before.getBlock();
            this.hits = 0;
            this.progress = 0;
        }
        if (!is(pos, this.block)) {
            if (!isSomethingFalling(pos)) {
                this.broken.put(pos, new Broken(this.block, this.ticks));
            }
            this.hitting = null;
            return;
        }
        this.hits++;
        this.progress += before.getDestroyProgress(ctx.player(), this.level, pos);
        if (this.progress > 3 || this.progress <= 0 && this.hits > NO_PROGRESS) {
            if (!unbreakable.isInARow()) {
                tell(pos, this.block);
            }
            final Block hit = this.block;
            unbreakable.add(pos, near -> is(near, hit));
            this.hitting = null;
        }
    }

    private boolean is(BlockPos pos, Block block) {
        return this.level.getBlockState(pos).getBlock() == block;
    }

    /**
     * @return Whether there's the same block again, or another one that we didn't place
     */
    private boolean isBack(BlockPos pos, Block was) {
        final BlockState now = this.level.getBlockState(pos);
        return now.is(was) || !now.canBeReplaced() && !ctx.player().isHolding(now.getBlock().asItem());
    }

    private boolean isMadeByLava(BlockPos pos) {
        final BlockState now = this.level.getBlockState(pos);
        return (now.is(Blocks.COBBLESTONE) || now.is(Blocks.STONE) || now.is(Blocks.OBSIDIAN) || now.is(Blocks.BASALT))
                && Arrays.stream(Direction.values()).anyMatch(side -> this.level.getFluidState(pos.relative(side)).is(FluidTags.LAVA));
    }

    /**
     * @return Whether gravel or the like is about to land there
     */
    private boolean isSomethingFalling(BlockPos pos) {
        return this.level.getBlockState(pos.above()).getBlock() instanceof FallingBlock
                || !this.level.getEntitiesOfClass(FallingBlockEntity.class, new AABB(pos).expandTowards(0, 16, 0)).isEmpty();
    }

    private static void tell(BlockPos pos, Block block) {
        Helper.HELPER.logDirect("Can't break " + block.getName().getString() + " at " + pos.toShortString() + ", going around it");
    }
}

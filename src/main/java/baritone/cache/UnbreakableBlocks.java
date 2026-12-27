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

package baritone.cache;

import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;

import java.util.function.Predicate;

/**
 * Where blocks turned out to be unbreakable, for example because the server protects them. Kept until the game closes.
 */
public final class UnbreakableBlocks {

    private static final int MAX_RADIUS = 8;

    // replaced and never changed, because path searches read it from their own threads
    private volatile LongSet positions = new LongOpenHashSet();
    private final Long2IntMap tries = new Long2IntOpenHashMap();
    private int inARow;

    public LongSet positions() {
        return this.positions;
    }

    /**
     * The block came back after we broke it. That can be a hiccup, so it gets another try, and the first one gets two.
     *
     * @return Whether it's unbreakable from now on
     */
    public boolean cameBack(BlockPos pos, Predicate<BlockPos> same) {
        if (this.tries.merge(pos.asLong(), 1, Integer::sum) < (this.inARow == 0 ? 3 : 2)) {
            return false;
        }
        add(pos, same);
        return true;
    }

    /**
     * @param same Whether there's the same kind of block. The more in a row we can't break, the more of those around it
     *             we skip, or else getting around a protected area would mean trying all of its blocks.
     */
    public void add(BlockPos pos, Predicate<BlockPos> same) {
        final int radius = Math.min(this.inARow++, MAX_RADIUS);
        final LongSet next = new LongOpenHashSet(this.positions);
        for (BlockPos near : BlockPos.betweenClosed(pos.offset(-radius, -radius, -radius), pos.offset(radius, radius, radius))) {
            if (near.equals(pos) || same.test(near)) {
                next.add(near.asLong());
            }
        }
        this.positions = next;
    }

    /**
     * @return Whether the last one that we tried couldn't be broken either
     */
    public boolean isInARow() {
        return this.inARow > 0;
    }

    public void broke() {
        this.inARow = 0;
    }

    public void forget() {
        this.positions = new LongOpenHashSet();
        this.tries.clear();
        this.inARow = 0;
    }
}

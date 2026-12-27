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

import net.minecraft.core.BlockPos;
import org.junit.Test;

import static org.junit.Assert.*;

public class UnbreakableBlocksTest {

    @Test
    public void skipsMoreAroundTheMoreInARow() {
        final UnbreakableBlocks blocks = new UnbreakableBlocks();
        assertFalse(blocks.cameBack(BlockPos.ZERO, pos -> true)); // can be a hiccup
        assertFalse(blocks.cameBack(BlockPos.ZERO, pos -> true));
        assertTrue(blocks.positions().isEmpty());
        assertTrue(blocks.cameBack(BlockPos.ZERO, pos -> true));
        assertEquals(1, blocks.positions().size());
        // one try less now, and only the same kind around it
        assertFalse(blocks.cameBack(new BlockPos(10, 0, 0), pos -> pos.getY() == 0));
        assertTrue(blocks.cameBack(new BlockPos(10, 0, 0), pos -> pos.getY() == 0));
        assertEquals(1 + 9, blocks.positions().size());
        blocks.broke();
        assertFalse(blocks.cameBack(new BlockPos(20, 0, 0), pos -> true));
        blocks.forget();
        assertTrue(blocks.positions().isEmpty());
    }
}

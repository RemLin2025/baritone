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

import net.minecraft.core.BlockPos;
import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.*;

public class ExcavateProcessTest {

    @Test
    public void findsWholeVein() {
        final Set<BlockPos> ore = Set.of(new BlockPos(0, 0, 0), new BlockPos(1, 1, 1), new BlockPos(1, 2, 1), new BlockPos(4, 2, 1));
        // corners count, gaps don't
        assertEquals(Set.of(new BlockPos(0, 0, 0), new BlockPos(1, 1, 1), new BlockPos(1, 2, 1)),
                ExcavateProcess.connected(BlockPos.ZERO, ore::contains, 200));
        assertEquals(50, ExcavateProcess.connected(BlockPos.ZERO, pos -> true, 50).size());
    }
}

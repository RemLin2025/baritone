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
import net.minecraft.core.Direction;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ExcavateProcessTest {

    @Test
    public void goesAroundInOneSweep() {
        for (Direction ahead : Direction.Plane.HORIZONTAL) {
            final BlockPos feet = new BlockPos(5, 60, -7);
            final List<BlockPos> order = ExcavateProcess.order(feet, ahead);
            assertEquals(27, new HashSet<>(order).size());
            assertTrue(order.stream().allMatch(pos -> Math.abs(pos.getX() - 5) <= 1 && Math.abs(pos.getZ() + 7) <= 1 && pos.getY() >= 60 && pos.getY() <= 62));
            for (int i = 1; i < order.size(); i++) {
                assertEquals(1, order.get(i).distManhattan(order.get(i - 1)));
            }
        }
    }
}

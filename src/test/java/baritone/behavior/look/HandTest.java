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

import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class HandTest {

    @Test
    public void wandersSlowlyToBothSides() {
        double min = 0, max = 0;
        for (int i = 0; i < 20000; i++) {
            final double now = Hand.wander(i);
            assertTrue(Math.abs(now - Hand.wander(i + 1)) < 0.08);
            min = Math.min(min, now);
            max = Math.max(max, now);
        }
        assertTrue(min >= -1 && min < -0.9 && max <= 1 && max > 0.9);
    }
}

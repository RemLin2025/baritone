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

import org.junit.Test;

import static org.junit.Assert.*;

public class BeelineTest {

    private static Beeline.Scan scan(Beeline.Ground ground, double toX, double toZ, double limit) {
        return Beeline.scan((x, z, y) -> {
            final int floor = ground.floor(x, z, y);
            return floor != Beeline.NONE && Math.abs(floor - y) <= 1 ? floor : Beeline.NONE;
        }, 0.5, 0.5, 64, toX, toZ, 0.3, limit);
    }

    @Test
    public void crossesOpenGroundAtAnyAngle() {
        final Beeline.Scan scan = scan((x, z, y) -> 64, 30.5, 11.5, Double.POSITIVE_INFINITY);
        assertEquals(Math.hypot(30, 11), scan.reached(), 1e-9);
        assertEquals(64, scan.y());
        assertEquals(Double.POSITIVE_INFINITY, scan.stepUp(), 0);
    }

    @Test
    public void followsHills() {
        final Beeline.Scan scan = scan((x, z, y) -> x < 5 ? 64 : x < 8 ? 65 : x < 12 ? 64 : 63, 20.5, 6.5, Double.POSITIVE_INFINITY);
        assertEquals(Math.hypot(20, 6), scan.reached(), 1e-9);
        assertEquals(63, scan.y());
        assertEquals(63, scan.lowest());
        assertEquals(4.5, scan.stepUp(), 0.5);
        assertEquals(64, scan((x, z, y) -> x < 12 ? 64 : 63, 20.5, 0.5, 6).lowest());
    }

    @Test
    public void stopsAtWhatItCannotCross() {
        assertEquals(4.3, scan((x, z, y) -> x < 5 ? 64 : 66, 20.5, 0.5, Double.POSITIVE_INFINITY).reached(), 0.3);
        assertEquals(4.3, scan((x, z, y) -> x < 5 ? 64 : 62, 20.5, 0.5, Double.POSITIVE_INFINITY).reached(), 0.3);
        // a hole that only the shoulder would touch
        assertTrue(scan((x, z, y) -> x == 5 && z == 1 ? Beeline.NONE : 64, 10.5, 1.5, Double.POSITIVE_INFINITY).reached() < 5);
    }
}

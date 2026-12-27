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

import static org.junit.Assert.*;

public class SmoothAxisTest {

    private static double turn(double goal, double lag, int fps, double seconds) {
        SmoothAxis axis = new SmoothAxis();
        double at = 0;
        for (int i = 0; i < Math.round(fps * seconds); i++) {
            at += axis.step(goal - at, lag, 1.0 / fps);
        }
        return at;
    }

    @Test
    public void easesInAndOutWithoutOvershooting() {
        SmoothAxis axis = new SmoothAxis();
        double at = 0, first = 0, biggest = 0, last = 0;
        for (int i = 0; i < 120; i++) {
            last = axis.step(90 - at, 0.125, 1 / 60.0);
            if (i == 0) {
                first = last;
            }
            assertTrue(last >= 0);
            biggest = Math.max(biggest, last);
            at += last;
        }
        assertTrue(first < biggest / 2);
        assertTrue(last < 0.01);
        assertEquals(90, at, 0.01);
    }

    @Test
    public void sameSpeedAtAnyFrameRate() {
        assertEquals(turn(90, 0.125, 30, 0.2), turn(90, 0.125, 240, 0.2), 1e-6);
    }

    @Test
    public void zeroLagSnaps() {
        assertEquals(90, new SmoothAxis().step(90, 0, 0.01), 0);
    }
}

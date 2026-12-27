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

import java.util.Random;

import static org.junit.Assert.*;

public class HabitsTest {

    @Test
    public void sameSeedIsTheSamePlayer() {
        final Habits a = new Habits(42);
        final Habits b = new Habits(42);
        assertEquals(a.reaction, b.reaction, 0);
        assertEquals(a.routeCost(-100, 37), b.routeCost(-100, 37), 0);
        assertNotEquals(a.reaction, new Habits(43).reaction, 0);
        assertNotEquals(a.routeCost(-100, 37), new Habits(43).routeCost(-100, 37), 0);
    }

    @Test
    public void routesNeverLookCheaperThanTheyAre() {
        final Habits habits = new Habits(7);
        final double max = 1 + habits.detour;
        double sum = 0;
        for (int x = -200; x < 200; x++) {
            for (int z = -200; z < 200; z++) {
                final double cost = habits.routeCost(x, z);
                assertTrue(cost >= 1 && cost <= max);
                assertEquals(habits.routeCost(x & ~7, z & ~7), cost, 0);
                sum += cost;
            }
        }
        assertEquals((1 + max) / 2, sum / 160000, 0.01);
    }

    @Test
    public void reactionsVaryAroundTheTypicalOne() {
        final Random random = new Random(1);
        final int[] seen = new int[20];
        for (int i = 0; i < 10000; i++) {
            seen[Habits.vary(4, random)]++;
        }
        assertEquals(0, seen[0]);
        for (int ticks = 2; ticks <= 7; ticks++) {
            assertTrue(ticks + " ticks", seen[ticks] > 300);
        }
        for (int ticks = 10; ticks < 20; ticks++) {
            assertEquals(0, seen[ticks]);
        }
    }
}

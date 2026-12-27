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

import java.util.Random;

/**
 * One made up player's habits. The same seed always gives the same player, so what varies from moment to moment varies
 * around the same tendencies: how quick they are, how often they look around, which way they like to walk.
 */
public final class Habits {

    private final long seed;
    /**
     * Typical ticks to react to something new
     */
    public final double reaction;
    /**
     * Typical ticks between looking around for no particular reason
     */
    public final double glanceInterval;
    /**
     * How much further they'd walk for a route that they like better
     */
    public final double detour;
    /**
     * Typical minutes of mining before doing something else
     */
    public final double miningMinutes;
    /**
     * How likely they are to rest or to tidy up when they stop mining. What's left is exploring.
     */
    public final double restChance;
    public final double tidyChance;

    public Habits(long seed) {
        this.seed = seed;
        final Random random = new Random(seed);
        this.reaction = 2 + random.nextDouble() * 3;
        this.glanceInterval = 200 + random.nextDouble() * 400;
        this.detour = 0.2 + random.nextDouble() * 0.2;
        this.miningMinutes = 3 + random.nextDouble() * 4;
        this.restChance = 0.2 + random.nextDouble() * 0.2;
        this.tidyChance = 0.2 + random.nextDouble() * 0.2;
    }

    /**
     * People are usually near their typical time, sometimes much slower and never much faster, which is a log-normal
     *
     * @return At least 1
     */
    public static int vary(double typical, Random random) {
        return (int) Math.max(1, Math.round(typical * Math.exp(Math.max(-2, Math.min(2, random.nextGaussian())) * 0.4)));
    }

    /**
     * @return What to multiply the cost of walking here by, from 1 to 1 + {@link #detour}. The same for each patch of
     * 8x8 blocks every time, so this player has favorite routes instead of wandering.
     */
    public double routeCost(int x, int z) {
        long hash = this.seed ^ (x >> 3) * 0x9E3779B97F4A7C15L ^ (z >> 3) * 0xC2B2AE3D27D4EB4FL;
        hash = (hash ^ hash >>> 30) * 0xBF58476D1CE4E5B9L;
        hash = (hash ^ hash >>> 27) * 0x94D049BB133111EBL;
        return 1 + this.detour * ((hash ^ hash >>> 31) >>> 11) * 0x1.0p-53;
    }
}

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

/**
 * Eases one camera axis toward a goal with a critically damped spring, so it speeds up and slows down like a hand on a
 * mouse and settles without wobbling. Works at any frame rate.
 */
public final class SmoothAxis {

    private double velocity;

    /**
     * @param delta Degrees left to the goal
     * @param lag   Roughly how many seconds the camera trails a moving goal
     * @param dt    Seconds since the last step
     * @return Degrees to turn by now
     */
    public double step(double delta, double lag, double dt) {
        if (lag <= 0) {
            this.velocity = 0;
            return delta;
        }
        // exact solution of x'' = -2wx' - w^2x, where x is the offset from the goal
        final double w = 2 / lag;
        final double decay = Math.exp(-w * dt);
        final double c = this.velocity - w * delta;
        final double left = (delta - c * dt) * decay;
        this.velocity = (this.velocity - w * c * dt) * decay;
        return delta - left;
    }

    public void reset() {
        this.velocity = 0;
    }
}

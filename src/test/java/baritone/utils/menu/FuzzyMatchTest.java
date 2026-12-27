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

package baritone.utils.menu;

import org.junit.Test;

import java.util.Comparator;
import java.util.List;

import static org.junit.Assert.*;

public class FuzzyMatchTest {

    private static final List<String> NAMES = List.of("diamond", "diamond ore", "block of diamond", "iron", "iron ore", "coal", "copper",
            "redstone", "emerald", "obsidian", "cobblestone", "cobbled deepslate", "mossy cobblestone", "stone", "oak log", "spruce log", "dark oak log", "glass", "ice", "sand");

    private static String best(String typed) {
        return NAMES.stream()
                .filter(name -> FuzzyMatch.score(typed, name) <= FuzzyMatch.LIMIT)
                .min(Comparator.comparingDouble(name -> FuzzyMatch.score(typed, name)))
                .orElse(null);
    }

    @Test
    public void findsWhatWasMeant() {
        assertEquals("diamond", best("diamonds"));
        assertEquals("diamond", best("dimond"));
        assertEquals("diamond", best("daimonds"));
        assertEquals("iron", best("irn"));
        assertEquals("obsidian", best("obsidain"));
        assertEquals("emerald", best("emrald"));
        assertEquals("cobblestone", best("cobble stone"));
        assertEquals("cobblestone", best("coblestone"));
        assertEquals("cobblestone", best("cobble"));
        assertEquals("spruce log", best("spruse logs"));
        assertEquals("oak log", best("log oak"));
        assertEquals("dark oak log", best("dark_oak_log"));
        assertEquals("glass", best("glass"));
    }

    @Test
    public void doesNotGuessWildly() {
        assertNull(best("xyzzy"));
        assertNull(best("pickaxe"));
        assertNull(best("redstone ice"));
        assertNull(best("!!"));
        assertNull(best(""));
    }
}

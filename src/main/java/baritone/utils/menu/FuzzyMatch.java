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

import java.util.Arrays;
import java.util.Locale;

/**
 * Scores how well something typed matches a name, forgiving typos, plurals, missing spaces and unfinished words
 */
final class FuzzyMatch {

    /**
     * Anything above this is a different word rather than a misspelling
     */
    static final double LIMIT = 0.36;

    private FuzzyMatch() {}

    /**
     * @return 0 for the same name, up to {@link #LIMIT} for a likely misspelling, and more for something else
     */
    static double score(String typed, String name) {
        return score(words(typed), words(name));
    }

    static double score(String[] a, String[] b) {
        if (a.length == 0 || b.length == 0) {
            return 1;
        }
        // word by word, in any order
        final boolean[] used = new boolean[b.length];
        double cost = 0;
        int letters = 0;
        for (String word : a) {
            double best = 1;
            int bestIndex = -1;
            for (int i = 0; i < b.length; i++) {
                final double c = used[i] ? 1 : wordCost(word, b[i]);
                if (c < best) {
                    best = c;
                    bestIndex = i;
                }
            }
            if (bestIndex == -1 || best > 0.4) {
                cost = Double.POSITIVE_INFINITY; // one word that fits nothing makes it another name
                break;
            }
            used[bestIndex] = true;
            cost += best * word.length();
            letters += word.length();
        }
        int unmatched = 0;
        for (boolean u : used) {
            unmatched += u ? 0 : 1;
        }
        final double byWord = cost / letters + Math.min(unmatched, 4) * 0.04;
        // and as a whole, for spaces in the wrong place. Stricter, because nearly any two words together resemble one of them.
        return Math.min(byWord, 2 * wordCost(String.join("", a), String.join("", b)));
    }

    private static double wordCost(String typed, String word) {
        if (typed.equals(word)) {
            return 0;
        }
        if (typed.length() >= 2 && word.startsWith(typed)) {
            return 0.1 + 0.1 * (word.length() - typed.length()) / word.length();
        }
        return Math.min(1, (double) typos(typed, word) / Math.max(typed.length(), word.length()));
    }

    static String[] words(String text) {
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
                .filter(word -> !word.isEmpty())
                .map(word -> word.length() > 3 && word.endsWith("s") && !word.endsWith("ss") ? word.substring(0, word.length() - 1) : word)
                .toArray(String[]::new);
    }

    /**
     * Letters to add, drop, change or swap with their neighbor to get from one to the other
     */
    private static int typos(String a, String b) {
        final int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) {
            for (int j = 0; j <= b.length(); j++) {
                if (i == 0 || j == 0) {
                    d[i][j] = i + j;
                    continue;
                }
                d[i][j] = Math.min(Math.min(d[i - 1][j], d[i][j - 1]) + 1, d[i - 1][j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
                }
            }
        }
        return d[a.length()][b.length()];
    }
}

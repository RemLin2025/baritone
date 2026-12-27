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

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;

import java.util.*;

/**
 * Finds the blocks that someone means by what they type
 */
final class BlockSearch {

    /**
     * Something to mine, by the name that people know it by. An ore includes its deepslate version.
     */
    record Kind(String name, List<Block> blocks, List<String[]> aliases) {

        private static Kind of(String name, List<Block> blocks, List<String> aliases) {
            return new Kind(name, List.copyOf(blocks), aliases.stream().map(FuzzyMatch::words).toList());
        }

        ItemStack icon() {
            return new ItemStack(this.blocks.get(0));
        }

        private double score(String[] typed) {
            double best = 1;
            for (String[] alias : this.aliases) {
                best = Math.min(best, FuzzyMatch.score(typed, alias));
            }
            return best;
        }
    }

    /**
     * @param kinds What they meant, or empty if that's anyone's guess
     */
    record Match(String typed, List<Kind> kinds, boolean corrected) {}

    private final List<Kind> single = new ArrayList<>();
    private final List<Kind> all = new ArrayList<>(); // including groups

    private final Map<String, Match> matched = new HashMap<>(); // a long list is read again after every letter

    BlockSearch() {
        final Map<String, Block> byId = new LinkedHashMap<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            // leaves out air, liquids and what can't be broken
            if (!new ItemStack(block).isEmpty() && !(block instanceof LiquidBlock) && block.defaultDestroyTime() >= 0) {
                byId.put(BuiltInRegistries.BLOCK.getKey(block).getPath(), block);
            }
        }
        final Map<String, List<Kind>> groups = new LinkedHashMap<>();
        groups.put("ore", new ArrayList<>());
        groups.put("log", new ArrayList<>());
        groups.put("leaves", new ArrayList<>());
        byId.forEach((id, block) -> {
            if (id.endsWith("_ore") && id.startsWith("deepslate_") && byId.containsKey(id.substring("deepslate_".length()))) {
                return; // part of the normal one
            }
            final List<Block> blocks = new ArrayList<>(List.of(block));
            final List<String> aliases = new ArrayList<>(List.of(id, block.getName().getString()));
            if (id.endsWith("_ore")) {
                if (byId.containsKey("deepslate_" + id)) {
                    blocks.add(byId.get("deepslate_" + id));
                }
                // people say what they want to get, not the block that it's in
                aliases.add(id.replace("_ore", "").replace("nether_quartz", "quartz"));
            } else if (id.equals("ancient_debris")) {
                aliases.add("netherite");
            }
            final Kind kind = Kind.of(block.getName().getString(), blocks, aliases);
            this.single.add(kind);
            groups.forEach((suffix, members) -> {
                if (id.endsWith("_" + suffix) && !id.startsWith("stripped_")) {
                    members.add(kind);
                }
            });
        });
        this.all.addAll(this.single);
        groups.forEach((suffix, members) -> {
            final String plural = suffix.equals("leaves") ? suffix : suffix + "s";
            this.all.add(Kind.of("All " + plural, members.stream().flatMap(kind -> kind.blocks.stream()).toList(),
                    suffix.equals("log") ? List.of("logs", "all logs", "wood", "all wood") : List.of(plural, "all " + plural)));
        });
    }

    /**
     * @return The best matches first
     */
    List<Kind> suggest(String typed, int limit) {
        record Scored(Kind kind, double score) {}
        final String[] words = FuzzyMatch.words(typed);
        return this.all.stream()
                .map(kind -> new Scored(kind, kind.score(words)))
                .filter(scored -> scored.score <= FuzzyMatch.LIMIT)
                .sorted(Comparator.comparingDouble(Scored::score).thenComparingInt(scored -> scored.kind.name.length()))
                .limit(limit)
                .map(Scored::kind)
                .toList();
    }

    /**
     * Reads a whole list, separated by commas, semicolons, line breaks or "and". Spaces work too, as long as each word is
     * a block of its own.
     */
    List<Match> parse(String text) {
        final List<Match> matches = new ArrayList<>();
        for (String part : text.split("[,;\\n]|\\s(?i:and)\\s")) {
            final String typed = part.trim();
            if (typed.isEmpty()) {
                continue;
            }
            final Match whole = this.matched.computeIfAbsent(typed, this::match);
            final List<Match> words = Arrays.stream(typed.split("\\s+")).map(word -> this.matched.computeIfAbsent(word, this::match)).toList();
            if (whole.kinds.isEmpty() && words.stream().noneMatch(match -> match.kinds.isEmpty())) {
                matches.addAll(words);
            } else {
                matches.add(whole);
            }
        }
        return matches;
    }

    private Match match(String typed) {
        final List<Kind> best = suggest(typed, 1);
        return new Match(typed, best, !best.isEmpty() && best.get(0).score(FuzzyMatch.words(typed)) > 0);
    }

    /**
     * @return One kind for each block, except that a group becomes its members, so that each can be removed
     */
    List<Kind> kindsOf(Collection<Block> blocks) {
        final Set<Kind> kinds = new LinkedHashSet<>();
        for (Block block : blocks) {
            this.single.stream().filter(kind -> kind.blocks.contains(block)).findFirst().ifPresent(kinds::add);
        }
        return List.copyOf(kinds);
    }
}

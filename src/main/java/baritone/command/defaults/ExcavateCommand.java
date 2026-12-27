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

package baritone.command.defaults;

import baritone.Baritone;
import baritone.api.IBaritone;
import baritone.api.command.Command;
import baritone.api.command.argument.IArgConsumer;
import baritone.api.command.datatypes.ForBlockOptionalMeta;
import baritone.api.command.exception.CommandException;
import baritone.api.utils.BlockOptionalMeta;
import baritone.api.utils.BlockOptionalMetaLookup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

public class ExcavateCommand extends Command {

    public ExcavateCommand(IBaritone baritone) {
        super(baritone, "excavate");
    }

    @Override
    public void execute(String label, IArgConsumer args) throws CommandException {
        final List<BlockOptionalMeta> ores = new ArrayList<>();
        while (args.hasAny()) {
            ores.add(args.getDatatypeFor(ForBlockOptionalMeta.INSTANCE));
        }
        ((Baritone) baritone).getExcavateProcess().excavate(new BlockOptionalMetaLookup(ores, Baritone.settings().mineDropsConsiderSilkTouch.value));
        logDirect("Mining everything around");
    }

    @Override
    public Stream<String> tabComplete(String label, IArgConsumer args) throws CommandException {
        while (args.has(2)) {
            args.getDatatypeFor(ForBlockOptionalMeta.INSTANCE);
        }
        return args.tabCompleteDatatype(ForBlockOptionalMeta.INSTANCE);
    }

    @Override
    public String getShortDesc() {
        return "Mine everything around you";
    }

    @Override
    public List<String> getLongDesc() {
        return Arrays.asList(
                "The excavate command mines everything up to 3 blocks beside and above you, moves a little forward the way you were facing and repeats. It is the fastest way to mine a lot of blocks.",
                "",
                "When it uncovers one of the blocks that you name, it mines the whole vein and comes back.",
                "",
                "Usage:",
                "> excavate - Mine everything around.",
                "> excavate <blocks...> - Also follow veins of these blocks.",
                "",
                "Examples:",
                "> excavate diamond_ore deepslate_diamond_ore"
        );
    }
}

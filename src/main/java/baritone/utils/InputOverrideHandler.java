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

package baritone.utils;

import baritone.Baritone;
import baritone.api.BaritoneAPI;
import baritone.api.event.events.TickEvent;
import baritone.api.process.IBaritoneProcess;
import baritone.api.utils.IInputOverrideHandler;
import baritone.api.utils.input.Input;
import baritone.behavior.Behavior;
import baritone.pathing.movement.MovementHelper;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

/**
 * An interface with the game's control system allowing the ability to
 * force down certain controls, having the same effect as if we were actually
 * physically forcing down the assigned key.
 *
 * @author Brady
 * @since 7/31/2018
 */
public final class InputOverrideHandler extends Behavior implements IInputOverrideHandler {

    private static final int HOLD_TICKS = 20; // enough to turn all the way around

    /**
     * Maps inputs to whether or not we are forcing their state down.
     */
    private final Map<Input, Boolean> inputForceStateMap = new HashMap<>();

    private final BlockBreakHelper blockBreakHelper;
    private final BlockPlaceHelper blockPlaceHelper;
    private int ticksSinceMining = HOLD_TICKS;

    public InputOverrideHandler(Baritone baritone) {
        super(baritone);
        this.blockBreakHelper = new BlockBreakHelper(baritone.getPlayerContext());
        this.blockPlaceHelper = new BlockPlaceHelper(baritone.getPlayerContext());
    }

    /**
     * Returns whether or not we are forcing down the specified {@link Input}.
     *
     * @param input The input
     * @return Whether or not it is being forced down
     */
    @Override
    public final boolean isInputForcedDown(Input input) {
        return input == null ? false : this.inputForceStateMap.getOrDefault(input, false);
    }

    /**
     * Sets whether or not the specified {@link Input} is being forced down.
     *
     * @param input  The {@link Input}
     * @param forced Whether or not the state is being forced
     */
    @Override
    public final void setInputForceState(Input input, boolean forced) {
        this.inputForceStateMap.put(input, forced);
    }

    /**
     * Clears the override state for all keys
     */
    @Override
    public final void clearAllKeys() {
        this.inputForceStateMap.clear();
    }

    @Override
    public final void onTick(TickEvent event) {
        if (event.getType() == TickEvent.Type.OUT) {
            return;
        }
        if (isInputForcedDown(Input.CLICK_LEFT)) {
            setInputForceState(Input.CLICK_RIGHT, false);
        }
        final boolean aimed = baritone.getLookBehavior().isAimOnTargetBlock();
        this.ticksSinceMining = isInputForcedDown(Input.CLICK_LEFT) ? 0 : this.ticksSinceMining + 1;
        final boolean holding = isHoldingToMine();
        final boolean left = holding || aimed && isInputForcedDown(Input.CLICK_LEFT);
        final boolean right = aimed && isInputForcedDown(Input.CLICK_RIGHT);
        final boolean click = holding || (left || right) && ctx.getSelectedBlock().map(pos -> baritone.getHabitBehavior().hasReacted(pos, right)).orElse(true);
        blockBreakHelper.tick(click && left);
        blockPlaceHelper.tick(click && right);

        if (inControl()) {
            if (ctx.player().input.getClass() != PlayerMovementInput.class) {
                ctx.player().input = new PlayerMovementInput(this);
            }
        } else {
            if (ctx.player().input.getClass() == PlayerMovementInput.class) { // allow other movement inputs that aren't this one, e.g. for a freecam
                ctx.player().input = new KeyboardInput(ctx.minecraft().options);
            }
        }
        // only set it if it was previously incorrect
        // gotta do it this way, or else it constantly thinks you're beginning a double tap W sprint lol
    }

    /**
     * @see baritone.api.Settings#holdToMine
     */
    private boolean isHoldingToMine() {
        if (!Baritone.settings().holdToMine.value || this.ticksSinceMining >= HOLD_TICKS || isInputForcedDown(Input.CLICK_RIGHT)) {
            return false;
        }
        final IBaritoneProcess process = baritone.getPathingControlManager().mostRecentInControl().filter(IBaritoneProcess::isActive).orElse(null);
        final BlockPos pos = ctx.getSelectedBlock().orElse(null);
        if (pos == null || pos.getY() < ctx.playerFeet().y) {
            return false;
        }
        if (process == baritone.getBuilderProcess()) {
            return baritone.getBuilderProcess().isIncorrect(pos) && canMine(pos);
        }
        return (process == baritone.getExcavateProcess() && baritone.getExcavateProcess().isInBox(pos) || process == baritone.getMineProcess()) && canMine(pos);
    }

    private boolean canMine(BlockPos pos) {
        final BlockState state = ctx.world().getBlockState(pos);
        return !state.hasBlockEntity() && !Baritone.settings().blocksToAvoidBreaking.value.contains(state.getBlock())
                && !MovementHelper.avoidBreaking(baritone.bsi, pos.getX(), pos.getY(), pos.getZ(), state);
    }

    private boolean inControl() {
        for (Input input : new Input[]{Input.MOVE_FORWARD, Input.MOVE_BACK, Input.MOVE_LEFT, Input.MOVE_RIGHT, Input.SNEAK, Input.JUMP}) {
            if (isInputForcedDown(input)) {
                return true;
            }
        }
        // if we are not primary (a bot) we should set the movementinput even when idle (not pathing)
        return baritone.getPathingBehavior().isPathing() || baritone != BaritoneAPI.getProvider().getPrimaryBaritone();
    }

    public BlockBreakHelper getBlockBreakHelper() {
        return blockBreakHelper;
    }
}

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

package baritone.behavior;

import baritone.Baritone;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.WorldEvent;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.behavior.look.Habits;
import baritone.behavior.look.Hand;
import baritone.utils.menu.BaritoneMenu;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * Player-like habits: reaction times, looking around, favorite routes. Only in worlds that the user hosts, because on
 * someone else's server these would amount to hiding a bot from the people who run it.
 */
public final class HabitBehavior extends Behavior {

    private static final int CLIFF_DROP = 5;
    private static final double MOB_RANGE = 16;

    private final Random random = new Random();
    private Habits habits;
    private final Hand hand;
    private int ticks;
    private KeyMapping menuKey;

    // reacting
    private BlockPos lastClicked;
    private boolean lastWasPlace;
    private int lastClickTick;
    private int waitTicks;

    // looking around
    private final Deque<Rotation> glances = new ArrayDeque<>();
    private Entity watching;
    private int glanceEnds;
    private int nextIdleGlance;
    private int nextCliffGlance;
    private boolean underground;
    private final Set<UUID> noticed = new HashSet<>();

    public HabitBehavior(Baritone baritone) {
        super(baritone);
        this.hand = new Hand(baritone.getPlayerContext(), this.random);
    }

    /**
     * @return Whether the user is hosting this world, be it single player or open to LAN
     */
    public static boolean isOwnWorld(Baritone baritone) {
        return baritone.getPlayerContext().minecraft().hasSingleplayerServer();
    }

    /**
     * @return This player's habits, or empty when they're turned off or this is someone else's server
     */
    public Optional<Habits> habits() {
        if (!Baritone.settings().playerHabits.value || !isOwnWorld(baritone) || ctx.player() == null) {
            return Optional.empty();
        }
        if (this.habits == null) {
            final long seed = Baritone.settings().habitSeed.value;
            this.habits = new Habits(seed != 0 ? seed : ctx.player().getUUID().getLeastSignificantBits());
        }
        return Optional.of(this.habits);
    }

    /**
     * @return How this player moves the mouse, or empty like {@link #habits()}
     */
    public Optional<Hand> hand() {
        return habits().map(h -> this.hand);
    }

    /**
     * @return Ticks until jumping again after landing. Usually a moment, and now and then they just run for a bit.
     */
    public int jumpDelay() {
        return habits().isEmpty() ? 0 : this.random.nextInt(6) == 0 ? Habits.vary(15, this.random) : this.random.nextInt(4);
    }

    @Override
    public void onWorldEvent(WorldEvent event) {
        this.habits = null; // picks up a changed seed
        this.lastClicked = null;
        this.noticed.clear();
        stopGlancing();
    }

    @Override
    public void onTick(TickEvent event) {
        if (event.getType() == TickEvent.Type.OUT) {
            return;
        }
        this.ticks++;
        checkMenuKey();
        if (habits().isEmpty() || !baritone.getPathingControlManager().mostRecentInControl().isPresent() || baritone.getExcavateProcess().isActive()) {
            stopGlancing();
            return;
        }
        if (this.ticks >= this.glanceEnds) {
            this.watching = null;
            this.glances.poll();
            this.glanceEnds = this.ticks + Habits.vary(12, this.random);
        }
        if (this.ticks % 5 == 0 && ctx.player().onGround()) {
            lookForSomethingInteresting();
        }
    }

    private void checkMenuKey() {
        final InputConstants.Key key;
        try {
            key = InputConstants.getKey("key.keyboard." + Baritone.settings().menuKey.value.toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return; // not a key, so the menu has none
        }
        // counts presses by itself, because a quick tap can begin and end between two ticks
        if (this.menuKey == null) {
            this.menuKey = new KeyMapping("Baritone menu", key.getValue(), KeyMapping.Category.MISC);
        } else if (!this.menuKey.matches(key)) {
            this.menuKey.setKey(key);
            KeyMapping.resetMapping();
        }
        if (this.menuKey.consumeClick() && ctx.minecraft().gui.screen() == null) {
            ctx.minecraft().gui.setScreen(new BaritoneMenu(baritone));
        }
    }

    /**
     * Called every tick that a click on a block is wanted and the crosshair is on it
     *
     * @return Whether this player would have reacted by now
     */
    public boolean hasReacted(BlockPos pos, boolean place) {
        // in the air or in water a late click means falling or drowning
        if (habits().isEmpty() || !ctx.player().onGround() || ctx.player().isInWater()) {
            return true;
        }
        if (!pos.equals(this.lastClicked) || place != this.lastWasPlace) {
            // the next block in a row is expected, so that's quicker
            final boolean expected = place == this.lastWasPlace && this.ticks - this.lastClickTick < 20;
            // and when mining everything the button just stays down
            this.waitTicks = expected && !place && baritone.getExcavateProcess().isActive() ? 0
                    : Habits.vary(this.habits.reaction / (expected ? 2 : 1), this.random);
            this.lastClicked = pos;
            this.lastWasPlace = place;
        }
        if (this.waitTicks > 0) {
            this.waitTicks--;
            return false;
        }
        this.lastClickTick = this.ticks;
        return true;
    }

    /**
     * @return Where to look instead of straight ahead, if something caught this player's eye
     */
    public Optional<Rotation> glance() {
        if (this.watching != null) {
            return Optional.of(RotationUtils.calcRotationFromVec3d(ctx.playerHead(), this.watching.getEyePosition(), ctx.playerRotations()));
        }
        return Optional.ofNullable(this.glances.peek());
    }

    private void stopGlancing() {
        this.watching = null;
        this.glances.clear();
    }

    private void lookForSomethingInteresting() {
        final Vec3 head = ctx.playerHead();
        // a mob that wasn't noticed yet comes before anything else
        for (Entity entity : ctx.world().getEntities(ctx.player(), ctx.player().getBoundingBox().inflate(MOB_RANGE), e -> e instanceof Enemy && e.isAlive())) {
            if (ctx.player().hasLineOfSight(entity) && this.noticed.add(entity.getUUID())) {
                stopGlancing();
                this.watching = entity;
                this.glanceEnds = this.ticks + Habits.vary(20, this.random);
                return;
            }
        }
        if (glance().isPresent()) {
            return;
        }
        final float yaw = ctx.playerRotations().getYaw();
        final int sky = ctx.world().getBrightness(LightLayer.SKY, ctx.playerFeet().above());
        if (!this.underground && sky <= 4) {
            this.underground = true;
            final int side = this.random.nextBoolean() ? 1 : -1;
            look(yaw + side * between(35, 70), between(-10, 15));
            look(yaw - side * between(35, 70), between(-10, 15));
            return;
        } else if (sky >= 12) {
            this.underground = false;
        }
        if (this.ticks >= this.nextCliffGlance && isCliffAhead()) {
            this.nextCliffGlance = this.ticks + 200;
            look(yaw + between(-15, 15), between(45, 65));
            return;
        }
        if (this.ticks >= this.nextIdleGlance) {
            if (this.nextIdleGlance != 0) {
                look(yaw + (this.random.nextBoolean() ? 1 : -1) * between(20, 80), between(-15, 15));
            }
            this.nextIdleGlance = this.ticks + Habits.vary(this.habits.glanceInterval, this.random);
        }
    }

    private void look(float yaw, float pitch) {
        if (this.glances.isEmpty()) {
            this.glanceEnds = this.ticks + Habits.vary(12, this.random);
        }
        this.glances.add(new Rotation(yaw, pitch));
    }

    private float between(float min, float max) {
        return min + this.random.nextFloat() * (max - min);
    }

    private boolean isCliffAhead() {
        final Vec3 motion = ctx.playerMotion().multiply(1, 0, 1);
        if (motion.length() < 0.05) {
            return false;
        }
        final Vec3 ahead = ctx.playerFeetAsVec().add(motion.normalize().scale(2.5));
        for (int down = 0; down <= CLIFF_DROP; down++) {
            final BlockPos pos = BlockPos.containing(ahead.x, ahead.y - down, ahead.z);
            if (!ctx.world().getBlockState(pos).getCollisionShape(ctx.world(), pos).isEmpty() || !ctx.world().getFluidState(pos).isEmpty()) {
                return false;
            }
        }
        return true;
    }
}

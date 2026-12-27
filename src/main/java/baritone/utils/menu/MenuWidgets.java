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

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.function.BooleanSupplier;

/**
 * The look of {@link BaritoneMenu}: flat, dark, with one accent color for the main action
 */
final class MenuWidgets {

    static final int PANEL = 0xF41B1D22;
    static final int SIDEBAR = 0xFF131418;
    static final int SURFACE = 0xFF24272E;
    static final int HOVER = 0xFF323640;
    static final int TEXT = 0xFFEDEFF2;
    static final int MUTED = 0xFFA3A9B3;
    static final int FAINT = 0xFF6B717C;
    static final int ACCENT = 0xFF5FE0C4;
    static final int ON_ACCENT = 0xFF10201C;
    static final int WARNING = 0xFFFF8A80;

    private MenuWidgets() {}

    static String fit(String text, int width) {
        final var font = Minecraft.getInstance().font;
        return font.width(text) <= width ? text : font.plainSubstrByWidth(text, Math.max(0, width - font.width("..."))) + "...";
    }

    enum Style { PRIMARY, QUIET, NAV }

    static final class FlatButton extends Button {

        private final Style style;
        private final BooleanSupplier current;

        FlatButton(int x, int y, int width, String label, Style style, BooleanSupplier current, Runnable action) {
            super(x, y, width, 20, Component.literal(label), button -> action.run(), DEFAULT_NARRATION);
            this.style = style;
            this.current = current;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics) {
            final var font = Minecraft.getInstance().font;
            final boolean on = this.current.getAsBoolean();
            final boolean lit = this.active && isHovered();
            final int fill = switch (this.style) {
                case PRIMARY -> !this.active ? SURFACE : lit ? 0xFF86F0D8 : ACCENT;
                case QUIET -> lit ? HOVER : SURFACE;
                case NAV -> on ? PANEL : lit ? SURFACE : 0;
            };
            graphics.fill(getX(), getY(), getRight(), getBottom(), fill);
            if (this.style == Style.NAV && on) {
                graphics.fill(getX(), getY(), getX() + 2, getBottom(), ACCENT);
            }
            if (isFocused()) {
                graphics.outline(getX(), getY(), getWidth(), getHeight(), TEXT);
            }
            final int color = !this.active ? FAINT : this.style == Style.PRIMARY ? ON_ACCENT : this.style == Style.NAV && !on ? MUTED : TEXT;
            final String label = fit(getMessage().getString(), getWidth() - 4);
            final int x = this.style == Style.NAV ? getX() + 8 : getX() + (getWidth() - font.width(label)) / 2;
            graphics.text(font, label, x, getY() + 6, color, false);
        }
    }

    /**
     * A setting with what it does written under it, instead of in a tooltip
     */
    static final class Switch extends Button {

        private final String detail;
        private final BooleanSupplier on;

        Switch(int x, int y, int width, String label, String detail, BooleanSupplier on, Runnable toggle) {
            super(x, y, width, 28, Component.literal(label), button -> toggle.run(),
                    narration -> Component.literal(label + ", " + (on.getAsBoolean() ? "on" : "off") + ". " + detail));
            this.detail = detail;
            this.on = on;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics) {
            final var font = Minecraft.getInstance().font;
            graphics.fill(getX(), getY(), getRight(), getBottom(), isHovered() ? HOVER : SURFACE);
            if (isFocused()) {
                graphics.outline(getX(), getY(), getWidth(), getHeight(), TEXT);
            }
            graphics.text(font, getMessage(), getX() + 6, getY() + 5, TEXT, false);
            graphics.text(font, fit(this.detail, getWidth() - 44), getX() + 6, getY() + 16, MUTED, false);
            final boolean isOn = this.on.getAsBoolean();
            final int left = getRight() - 28;
            final int top = getY() + 9;
            graphics.fill(left, top, left + 20, top + 10, isOn ? ACCENT : FAINT);
            graphics.fill(left + (isOn ? 11 : 1), top + 1, left + (isOn ? 19 : 9), top + 9, isOn ? ON_ACCENT : TEXT);
        }
    }

    static final class Rows extends ObjectSelectionList<Row> {

        Rows(int x, int y, int width, int height) {
            super(Minecraft.getInstance(), width, height, y, 18);
            setX(x);
        }

        void add(Row row) {
            addEntry(row);
        }

        void clear() {
            clearEntries();
            setScrollAmount(0);
        }

        /**
         * Moves the highlight without moving the keyboard focus, for suggestions under a text box
         */
        void highlight(int offset) {
            if (!children().isEmpty()) {
                final Row row = children().get(Math.clamp(children().indexOf(getSelected()) + offset, 0, children().size() - 1));
                setSelected(row);
                scrollToEntry(row);
            }
        }

        @Override
        public int getRowWidth() {
            return this.width - (maxScrollAmount() > 0 ? 10 : 0);
        }

        @Override
        public int getRowLeft() {
            return getX();
        }

        @Override
        protected int scrollBarX() {
            return getRight() - 6;
        }

        @Override
        protected void extractListBackground(GuiGraphicsExtractor graphics) {
            graphics.fill(getX(), getY(), getRight(), getBottom(), SIDEBAR);
        }

        @Override
        protected void extractListSeparators(GuiGraphicsExtractor graphics) {}

        @Override
        protected void extractSelection(GuiGraphicsExtractor graphics, Row row, int outlineColor) {
            graphics.fill(row.getX(), row.getY(), row.getX() + row.getWidth(), row.getY() + row.getHeight(), HOVER);
        }
    }

    static final class Row extends ObjectSelectionList.Entry<Row> {

        private final ItemStack icon; // may be null
        private final String title;
        private final int titleWidth; // lines up the details, or 0 to put each right after its title
        private final String detail;
        private final int color;
        private final Runnable open; // may be null
        private final Runnable remove; // may be null

        Row(ItemStack icon, String title, int titleWidth, String detail, int color, Runnable open, Runnable remove) {
            this.icon = icon;
            this.title = title;
            this.titleWidth = titleWidth;
            this.detail = detail;
            this.color = color;
            this.open = open;
            this.remove = remove;
        }

        void open() {
            if (this.open != null) {
                this.open.run();
            }
        }

        private boolean isOverRemove(double x) {
            return this.remove != null && x >= getX() + getWidth() - 18;
        }

        @Override
        public Component getNarration() {
            return Component.literal(this.title + ". " + this.detail);
        }

        @Override
        public void extractContent(GuiGraphicsExtractor graphics, boolean hovered) {
            final var font = Minecraft.getInstance().font;
            int x = getX() + 5;
            final int y = getY() + 5;
            final int right = getX() + getWidth() - (this.remove == null ? 4 : 20);
            if (this.icon != null) {
                graphics.fakeItem(this.icon, x - 2, getY() + 1);
                x += 18;
            }
            final String shown = fit(this.title, this.titleWidth == 0 ? right - x : this.titleWidth - 6);
            graphics.text(font, shown, x, y, this.color, false);
            x += this.titleWidth == 0 ? font.width(shown) + 6 : this.titleWidth;
            if (right - x > 20) {
                graphics.text(font, fit(this.detail, right - x), x, y, MUTED, false);
            }
            if (this.remove != null) {
                graphics.text(font, "x", getX() + getWidth() - 12, y, hovered && isOverRemove(graphics.mouseX()) ? WARNING : MUTED, false);
            }
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            if (!event.isLeftMouse()) {
                return false;
            }
            if (isOverRemove(event.x())) {
                this.remove.run();
            } else {
                open();
            }
            return true;
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (this.remove != null && (event.key() == InputConstants.KEY_DELETE || event.key() == InputConstants.KEY_BACKSPACE)) {
                this.remove.run();
                return true;
            }
            if (this.open != null && event.isSelection()) {
                open();
                return true;
            }
            return false;
        }
    }
}

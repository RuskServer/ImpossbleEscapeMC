package com.lunar_prototype.impossbleEscapeMC.gui;

import com.lunar_prototype.impossbleEscapeMC.util.FontWidths;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

import java.util.function.Consumer;

/** PDAの液晶と物理キーに文字を重ねる。座標はチェスト左上を起点とする。 */
public final class PdaTerminal {
    public static final TextColor INK = TextColor.color(0xb9c5a1);
    public static final TextColor DIM = TextColor.color(0x9caa87);
    public static final TextColor PRIMARY = TextColor.color(0xdde4be);
    public static final TextColor KEY = TextColor.color(0xc6b68b);
    public static final TextColor DANGER = TextColor.color(0xd5ad92);
    private static final Key DEFAULT = Key.key("minecraft", "default");
    private final DialogLine line;

    private PdaTerminal(DialogLine line) {
        this.line = line;
    }

    public static Component title(GuiBackground background, String title, String state, Consumer<PdaTerminal> content) {
        return title(background, title, state, null, content);
    }

    public static Component title(GuiBackground background, String title, String state, InventoryPanel.Bag bag,
                                  Consumer<PdaTerminal> content) {
        return background.terminalTitle(bag, line -> {
            PdaTerminal terminal = new PdaTerminal(line);
            terminal.draw(DEFAULT, 53, title, INK);
            if (state != null) terminal.headerRight(163, state);
            content.accept(terminal);
        });
    }

    public void headerRight(int right, String value) {
        headerLabel(right - FontWidths.width(value), value);
    }

    public void headerLabel(int x, String value) {
        draw(DEFAULT, x, value, DIM);
    }

    public void label(int slot, int offset, String value, TextColor color) {
        row(slot / 9, 8 + slot % 9 * 18 + offset, value, color);
    }

    public void right(int row, int right, String value, TextColor color) {
        row(row, right - FontWidths.width(value), value, color);
    }

    public void key(int slot, String value, TextColor color) {
        label(slot, 17, value, color);
    }

    private void row(int row, int x, String value, TextColor color) {
        draw(Key.key("iem", "shift_" + (16 + row * 18)), x, value, color);
    }

    private void draw(Key font, int x, String value, TextColor color) {
        line.moveTo(x - 8).text(font, value, color, null, null);
    }
}

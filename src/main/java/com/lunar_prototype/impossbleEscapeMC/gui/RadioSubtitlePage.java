package com.lunar_prototype.impossbleEscapeMC.gui;

import net.kyori.adventure.key.Key;

/** 240 GUI pxの字幕を左右2枚に分けて描く。字の配置は search_radio_subtitle.py と共通。 */
public record RadioSubtitlePage(int index, boolean english) {
    public static final int HALF_WIDTH = 120;

    public Key font(boolean chest) {
        return Key.key("iem", (chest ? "search_radio_" : "radio_hud_") + (english ? "en" : "ja"));
    }

    public char glyph(int rowVariant, int side) {
        return (char)(0xE000 + 12 * index + 2 * rowVariant + side);
    }
}

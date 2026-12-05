package com.lunar_prototype.impossbleEscapeMC.api.message;

import com.lunar_prototype.impossbleEscapeMC.gui.TerminalPalette;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

/** プレイヤー向けチャットの行頭と本文を、PDAの端末色に揃える。 */
final class ChatAppearance {
    private ChatAppearance() {}

    static Component format(Component text, MessageLevel level) {
        if (text.equals(Component.empty()) || text.equals(Component.newline())) return text;
        TextColor accent = switch (level) {
            case INFO -> TerminalPalette.AMBER_DIM;
            case SUCCESS -> TerminalPalette.OK;
            case WARNING -> TerminalPalette.AMBER;
            case ERROR -> TerminalPalette.NG;
            case DEBUG -> TerminalPalette.DIM;
        };
        // 操作付きの本文と別の子にして、行頭にクリックやホバーを継承させない。
        return Component.empty().color(TerminalPalette.INK)
                .append(Component.text("│ ", accent))
                .append(terminalColors(text, NamedTextColor.WHITE));
    }

    private static Component terminalColors(Component text, TextColor inherited) {
        TextColor originalColor = text.color() == null ? inherited : text.color();
        // アイテムの表示名（レア度色を含む）と専用フォントの字形は元のスタイルを使う。
        if (text.font() != null || (text.hoverEvent() != null && text.hoverEvent().action() == HoverEvent.Action.SHOW_ITEM)) {
            return text.colorIfAbsent(originalColor);
        }
        if (text.color() instanceof NamedTextColor color) {
            TextColor replacement = switch (color.toString()) {
                case "white" -> TerminalPalette.NAME;
                case "gray" -> TerminalPalette.NOTE;
                case "dark_gray" -> TerminalPalette.DIM;
                case "yellow", "gold" -> TerminalPalette.AMBER;
                case "green", "dark_green" -> TerminalPalette.OK;
                case "red", "dark_red" -> TerminalPalette.NG;
                default -> color;
            };
            text = text.color(replacement);
        }
        if (text.children().isEmpty()) return text;
        return text.children(text.children().stream().map(child -> terminalColors(child, originalColor)).toList());
    }
}

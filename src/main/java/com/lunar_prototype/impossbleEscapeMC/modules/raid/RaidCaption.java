package com.lunar_prototype.impossbleEscapeMC.modules.raid;

import com.lunar_prototype.impossbleEscapeMC.gui.RadioSubtitlePage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.Plugin;

/** 発話開始からのtickで字幕を送る。HUDと漁り画面は同じページを参照する。 */
enum RaidCaption {
    ITEM(0, 86, 0), ZONE(1, 98, 0), BOSS(2, 199, 38, 117),
    WARNING(4, 120, 0, 65), BROADCAST(6, 267, 0, 83, 124, 220),
    MISSILES(10, 43, 0), EMP(11, 83, 0), STATIC(12, 16, 0);

    private static final String KEY = "iem.raid.voice.caption";
    private record Playback(RaidCaption caption, int start, boolean english) {}
    private final int first, duration;
    private final int[] starts;

    RaidCaption(int first, int duration, int... starts) {
        this.first = first;
        this.duration = duration;
        this.starts = starts;
    }

    int pageAt(int age) {
        if (age >= duration) return -1;
        for (int i = starts.length - 1; i >= 0; i--) {
            if (age >= starts[i]) return first + i;
        }
        return -1;
    }

    void start(Player player, Plugin plugin) {
        String language = player.locale().getLanguage();
        boolean english = language.equals("en") || (!language.equals("ja") &&
                plugin.getConfig().getString("messages.default-language", "ja_jp").startsWith("en"));
        player.setMetadata(KEY, new FixedMetadataValue(plugin, new Playback(this, Bukkit.getCurrentTick(), english)));
    }

    static RadioSubtitlePage current(Player player, Plugin plugin) {
        if (!player.hasMetadata(KEY)) return null;
        for (var value : player.getMetadata(KEY)) {
            if (value.getOwningPlugin() != plugin || !(value.value() instanceof Playback playback)) continue;
            int age = Bukkit.getCurrentTick() - playback.start();
            int page = playback.caption().pageAt(age);
            if (age >= playback.caption().duration) clear(player, plugin);
            return page < 0 ? null : new RadioSubtitlePage(page, playback.english());
        }
        return null;
    }

    static void clear(Player player, Plugin plugin) {
        player.removeMetadata(KEY, plugin);
    }
}

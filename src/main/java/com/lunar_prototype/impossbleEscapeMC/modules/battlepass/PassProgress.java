package com.lunar_prototype.impossbleEscapeMC.modules.battlepass;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** プレイヤー保存の一部として報酬・所持金・スキンと同じ写しに保存する。 */
public final class PassProgress {
    final String season;
    int xp;
    int crates;
    int guaranteedCrates;
    final Set<Integer> claimedTiers = new HashSet<>();
    final Set<String> claimedTasks = new HashSet<>();
    final Map<String, Integer> tasks = new HashMap<>();
    final Map<String, Set<String>> sources = new HashMap<>();
    final Set<String> advancedRaids = new HashSet<>();
    final Set<String> recordedRaids = new HashSet<>();
    String day = "";

    public PassProgress(String season) {
        this.season = season;
    }

    public boolean belongsTo(String id) {
        return season.equals(id);
    }

    void rollover(String key) {
        if (key.equals(day)) return;
        tasks.keySet().removeIf(k -> k.startsWith("d:"));
        claimedTasks.removeIf(k -> k.startsWith("d:"));
        sources.keySet().removeIf(k -> k.startsWith("d:"));
        day = key;
    }
}

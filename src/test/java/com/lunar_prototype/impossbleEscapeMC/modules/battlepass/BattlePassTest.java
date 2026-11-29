package com.lunar_prototype.impossbleEscapeMC.modules.battlepass;

import com.google.gson.Gson;
import com.lunar_prototype.impossbleEscapeMC.modules.core.PlayerData;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class BattlePassTest {
    @Test void earlyCrateAndFinalTierUseThePlannedCurve() {
        assertEquals(1,BattlePass.tier(599));
        assertEquals(2,BattlePass.tier(650));
        assertEquals(20,BattlePass.tier(18_600));
        assertEquals(110_000,Arrays.stream(BattlePass.REWARDS).filter(r->r>0).sum());
        assertEquals(0,BattlePass.REWARDS[1]);
        assertEquals(-1,BattlePass.REWARDS[19]);
    }

    @Test void oneSaveKeepsCratesClaimsBalanceAndPersonalSkin() {
        Gson gson=new Gson();
        PlayerData player=new PlayerData(UUID.randomUUID());
        PassProgress pass=player.battlePass("2030-01-01");
        pass.rollover("2030-01-01");
        pass.xp=650;
        pass.claimedTiers.add(2);
        pass.guaranteedCrates=1;
        pass.claimedTasks.add("d:extract");
        pass.tasks.put("w1:extract",2);
        pass.sources.put("w1:reach",Set.of("lab"));
        player.setBalance(5_000);
        player.unlockGunSkin("sand");
        PlayerData restored=gson.fromJson(gson.toJson(player),PlayerData.class);
        PassProgress saved=restored.battlePass("2030-01-01");
        assertFalse(BattlePass.tierReady(saved,2));
        assertEquals(1,saved.guaranteedCrates);
        assertEquals(5_000,restored.getBalance());
        assertTrue(restored.hasGunSkin("sand"));
        saved.rollover("2030-01-02");
        assertFalse(saved.claimedTasks.contains("d:extract"));
        assertEquals(2,saved.tasks.get("w1:extract"));
        assertEquals(Set.of("lab"),saved.sources.get("w1:reach"));
        assertEquals(0,restored.battlePass("2030-02-01").xp);
        assertTrue(restored.hasGunSkin("sand"));
    }
}

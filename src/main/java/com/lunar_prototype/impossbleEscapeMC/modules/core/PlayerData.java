package com.lunar_prototype.impossbleEscapeMC.modules.core;

import com.lunar_prototype.impossbleEscapeMC.modules.weight.WeightStage;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * プレイヤーのデータを保持するデータクラス (POJO)
 * GSONによってJSONにシリアライズされる
 */
public class PlayerData {
    private final UUID uuid;
    private double balance;
    private int level;
    private long experience;
    private int extractions;

    // 重量システム
    private int currentWeight; // グラム単位
    private WeightStage weightStage;

    // スタミナシステム
    private float stamina;
    private long lastStaminaActionTime;
    private boolean isExhausted;

    // Stash
    private int stashLevel;
    private java.util.Map<Integer, String> stashPages; // Page index (1-based) to Base64 serialized inventory

    // トレーダーの購入制限用: キーは "traderId_itemId"
    private java.util.Map<String, Integer> dailyPurchases;
    private long lastResetTimestamp;

    // 非表示フラグ: メモリ上での変更があった場合にtrueにする
    private transient boolean dirty;

    // 状態異常システム
    private boolean legFracture;
    private boolean armFracture;
    private int bleedingLevel; // 0: なし, 1以上: 出血中
    private long painkillerUntil; // 鎮痛効果終了時間 (ms)
    private long lastPainkillerTrigger; // 最後の自動鎮痛発動時間 (ms)

    // 興奮剤システム
    private transient boolean excitantActive; // 興奮剤がアクティブかどうか
    private long excitantExpiryTime; // 興奮剤の効果が切れる時間 (ms)

    // クエストシステム
    private java.util.Map<String, com.lunar_prototype.impossbleEscapeMC.modules.quest.ActiveQuest> activeQuests;
    private java.util.List<String> completedQuests;
    /** 旧JSONに無い時は0。新規データは現行版から開始する。 */
    private int questlineVersion;
    private java.util.Set<String> retainedTradeUnlocks;
    /** レイド状態とプレイヤーデータの保存順がずれても、同じ報酬を二度渡さない。 */
    private java.util.Set<String> rewardedRaidSessions;

    private com.lunar_prototype.impossbleEscapeMC.modules.battlepass.PassProgress battlePass;

    public com.lunar_prototype.impossbleEscapeMC.modules.battlepass.PassProgress battlePass(String season) {
        if (battlePass == null || !battlePass.belongsTo(season)) {
            battlePass = new com.lunar_prototype.impossbleEscapeMC.modules.battlepass.PassProgress(season);
            dirty = true;
        }
        return battlePass;
    }

    private java.util.Set<String> unlockedGunSkins;

    public boolean hasGunSkin(String skin) {
        return "default".equals(skin) || unlockedGunSkins != null && unlockedGunSkins.contains(skin);
    }

    public boolean unlockGunSkin(String skin) {
        if (hasGunSkin(skin)) return false;
        if (unlockedGunSkins == null) unlockedGunSkins = ConcurrentHashMap.newKeySet();
        unlockedGunSkins.add(java.util.Objects.requireNonNull(skin));
        dirty = true;
        return true;
    }

    public boolean recordRaidReward(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) throw new IllegalArgumentException("レイドIDが必要です");
        if (rewardedRaidSessions == null) rewardedRaidSessions = new java.util.HashSet<>();
        boolean added = rewardedRaidSessions.add(sessionId);
        if (added) dirty = true;
        return added;
    }

    // プレイヤー個人設定
    private boolean cancelAdsOnSprint;
    /** レイドの HUD のコンパスに脱出地点を出さない (初期値 false = 出す。古いデータに無い項目も false になる) */
    private boolean hideExtractMarkers;
    /** 最後に支給装備を受け取った時刻 (ミリ秒。受け取ったことが無ければ 0) */
    private long lastSupplyTime;
    /** 初期物資をまだ受け取っていない (初めてのプレイヤーのデータを作った時だけ立てる。StarterKit が入れたら下ろす) */
    private boolean starterKitPending;
    private java.util.Map<String, String> keybinds;

    // 隠れ家システム
    private java.util.Map<String, Integer> hideoutLevels;
    private int hideoutIndex; // 隠れ家の配置場所を決めるインデックス (-1: 未割り当て)
    private int hideoutBuiltVersion = -1; // 隠れ家を建てた時の建築データの版 (HideoutLayout#version。違えば次に入った時に建て直す)

    // スキルツリー (習得したノードの id。SkillCatalog)
    private java.util.Set<String> skills;

    // 隠れ家の作る設備の製作のキュー (設備の id → 並び順の製作)
    private java.util.Map<String, java.util.List<com.lunar_prototype.impossbleEscapeMC.modules.craft.CraftJob>> craftQueues;

    public PlayerData(UUID uuid) {
        this.uuid = uuid;
        this.balance = 0.0;
        this.level = 1;
        this.experience = 0;
        this.currentWeight = 0;
        this.weightStage = WeightStage.LIGHT;
        this.stamina = 100.0f;
        this.lastStaminaActionTime = 0L;
        this.isExhausted = false;
        this.stashLevel = 1;
        this.stashPages = new ConcurrentHashMap<>();
        this.dailyPurchases = new ConcurrentHashMap<>();
        this.lastResetTimestamp = System.currentTimeMillis();
        this.dirty = false;
        
        this.legFracture = false;
        this.armFracture = false;
        this.bleedingLevel = 0;
        this.painkillerUntil = 0;
        this.lastPainkillerTrigger = 0;

        this.excitantActive = false;
        this.excitantExpiryTime = 0L;

        this.activeQuests = new ConcurrentHashMap<>();
        this.completedQuests = new CopyOnWriteArrayList<>();
        this.questlineVersion = com.lunar_prototype.impossbleEscapeMC.modules.quest.QuestlineMigration.CURRENT_VERSION;
        this.retainedTradeUnlocks = ConcurrentHashMap.newKeySet();
        
        this.cancelAdsOnSprint = true;
        this.keybinds = new ConcurrentHashMap<>();
        // デフォルトのキーバインド設定
        this.keybinds.put("RELOAD", "DROP"); // デフォルト: アイテムを落とす(Q)キー
        this.keybinds.put("FIREMODE", "SWAP_HAND"); // デフォルト: オフハンド切り替え(F)キー

        this.hideoutLevels = new ConcurrentHashMap<>();
        this.hideoutIndex = -1;
    }

    public java.util.Map<String, com.lunar_prototype.impossbleEscapeMC.modules.quest.ActiveQuest> getActiveQuests() {
        if (activeQuests == null) activeQuests = new ConcurrentHashMap<>();
        return activeQuests;
    }

    public java.util.List<String> getCompletedQuests() {
        if (completedQuests == null) completedQuests = new CopyOnWriteArrayList<>();
        return completedQuests;
    }

    public boolean isQuestCompleted(String questId) {
        return getCompletedQuests().contains(questId);
    }

    public void completeQuest(String questId) {
        if (!isQuestCompleted(questId)) {
            getCompletedQuests().add(questId);
            getActiveQuests().remove(questId);
            this.dirty = true;
        }
    }

    public int getQuestlineVersion(){return questlineVersion;}
    public void setQuestlineVersion(int version) {
        if(questlineVersion!=version){questlineVersion=version;dirty=true;}
    }
    public boolean hasRetainedTradeUnlock(String key) {
        return key!=null&&retainedTradeUnlocks!=null&&retainedTradeUnlocks.contains(key);
    }
    public void retainTradeUnlock(String key) {
        if(retainedTradeUnlocks==null)retainedTradeUnlocks=ConcurrentHashMap.newKeySet();
        if(retainedTradeUnlocks.add(java.util.Objects.requireNonNull(key)))dirty=true;
    }

    public int getCurrentWeight() {
        return currentWeight;
    }

    public void setCurrentWeight(int currentWeight) {
        if (this.currentWeight != currentWeight) {
            this.currentWeight = currentWeight;
            this.dirty = true;
            // ステージも合わせて更新
            this.weightStage = WeightStage.getFromWeight(currentWeight);
        }
    }

    public WeightStage getWeightStage() {
        if (weightStage == null) {
            weightStage = WeightStage.getFromWeight(currentWeight);
        }
        return weightStage;
    }

    public void setWeightStage(WeightStage weightStage) {
        if (this.weightStage != weightStage) {
            this.weightStage = weightStage;
            this.dirty = true;
        }
    }

    public float getStamina() {
        return stamina;
    }

    public void setStamina(float stamina) {
        float clampedStamina = Math.max(0, Math.min(100, stamina));
        if (this.stamina != clampedStamina) {
            this.stamina = clampedStamina;
            this.dirty = true;
        }
    }

    public long getLastStaminaActionTime() {
        return lastStaminaActionTime;
    }

    public void setLastStaminaActionTime(long lastStaminaActionTime) {
        if (this.lastStaminaActionTime != lastStaminaActionTime) {
            this.lastStaminaActionTime = lastStaminaActionTime;
            this.dirty = true;
        }
    }

    public boolean isExhausted() {
        return isExhausted;
    }

    public void setExhausted(boolean exhausted) {
        if (this.isExhausted != exhausted) {
            this.isExhausted = exhausted;
            this.dirty = true;
        }
    }

    public int getStashLevel() {
        // 保管庫の強化を容量にも反映する。旧データで解放済みの容量は縮めない。
        return Math.max(Math.max(1, stashLevel), getHideoutLevel("stash"));
    }

    public void setStashLevel(int stashLevel) {
        if (this.stashLevel != stashLevel) {
            this.stashLevel = stashLevel;
            this.dirty = true;
        }
    }

    public java.util.Map<Integer, String> getStashPages() {
        if (stashPages == null) stashPages = new ConcurrentHashMap<>();
        return stashPages;
    }

    public void setStashPage(int page, String data) {
        getStashPages().put(page, data);
        this.dirty = true;
    }

    public boolean hasLegFracture() {
        return legFracture;
    }

    public void setLegFracture(boolean legFracture) {
        if (this.legFracture != legFracture) {
            this.legFracture = legFracture;
            this.dirty = true;
        }
    }

    public boolean hasArmFracture() {
        return armFracture;
    }

    public void setArmFracture(boolean armFracture) {
        if (this.armFracture != armFracture) {
            this.armFracture = armFracture;
            this.dirty = true;
        }
    }

    public int getBleedingLevel() {
        return bleedingLevel;
    }

    public void setBleedingLevel(int bleedingLevel) {
        if (this.bleedingLevel != bleedingLevel) {
            this.bleedingLevel = bleedingLevel;
            this.dirty = true;
        }
    }

    public long getPainkillerUntil() {
        return painkillerUntil;
    }

    public void setPainkillerUntil(long painkillerUntil) {
        if (this.painkillerUntil != painkillerUntil) {
            this.painkillerUntil = painkillerUntil;
            this.dirty = true;
        }
    }

    public boolean isPainkillerActive() {
        return System.currentTimeMillis() < painkillerUntil;
    }

    public boolean isExcitantActive() {
        // 効果終了時刻を過ぎていたら自動的に非アクティブと判断
        if (excitantActive && System.currentTimeMillis() >= excitantExpiryTime) {
            excitantActive = false;
            dirty = true;
        }
        return excitantActive;
    }

    public void activateExcitant(long durationMillis) {
        this.excitantActive = true;
        this.excitantExpiryTime = System.currentTimeMillis() + durationMillis;
        this.dirty = true;
    }

    public void deactivateExcitant() {
        if (this.excitantActive) { // アクティブな場合のみ変更
            this.excitantActive = false;
            this.excitantExpiryTime = 0L;
            this.dirty = true;
        }
    }

    public long getLastPainkillerTrigger() {
        return lastPainkillerTrigger;
    }

    public void setLastPainkillerTrigger(long lastPainkillerTrigger) {
        if (this.lastPainkillerTrigger != lastPainkillerTrigger) {
            this.lastPainkillerTrigger = lastPainkillerTrigger;
            this.dirty = true;
        }
    }

    public java.util.Map<String, Integer> getDailyPurchases() {
        if (dailyPurchases == null) dailyPurchases = new ConcurrentHashMap<>();
        return dailyPurchases;
    }

    public long getLastResetTimestamp() {
        return lastResetTimestamp;
    }

    public void setLastResetTimestamp(long lastResetTimestamp) {
        if (this.lastResetTimestamp != lastResetTimestamp) {
            this.lastResetTimestamp = lastResetTimestamp;
            this.dirty = true;
        }
    }

    public void incrementPurchase(String key) {
        int current = getDailyPurchases().getOrDefault(key, 0);
        getDailyPurchases().put(key, current + 1);
        this.dirty = true;
    }

    public void clearDailyPurchases() {
        getDailyPurchases().clear();
        this.lastResetTimestamp = System.currentTimeMillis();
        this.dirty = true;
    }

    public UUID getUuid() {
        return uuid;
    }

    public double getBalance() {
        return balance;
    }

    public void setBalance(double balance) {
        if (this.balance != balance) {
            this.balance = balance;
            this.dirty = true;
        }
    }

    public int getLevel() {
        return level;
    }

    public void setLevel(int level) {
        if (this.level != level) {
            this.level = level;
            this.dirty = true;
        }
    }

    public long getExperience() {
        return experience;
    }

    public void setExperience(long experience) {
        if (this.experience != experience) {
            this.experience = experience;
            this.dirty = true;
        }
    }

    public int getExtractions() {
        return extractions;
    }

    public void setExtractions(int extractions) {
        if (this.extractions != extractions) {
            this.extractions = extractions;
            this.dirty = true;
        }
    }

    public boolean isDirty() {
        return dirty;
    }

    public void setDirty(boolean dirty) {
        this.dirty = dirty;
    }

    public boolean isCancelAdsOnSprint() {
        return cancelAdsOnSprint;
    }

    public void setCancelAdsOnSprint(boolean cancelAdsOnSprint) {
        if (this.cancelAdsOnSprint != cancelAdsOnSprint) {
            this.cancelAdsOnSprint = cancelAdsOnSprint;
            this.dirty = true;
        }
    }

    public long getLastSupplyTime() {
        return lastSupplyTime;
    }

    public void setLastSupplyTime(long lastSupplyTime) {
        if (this.lastSupplyTime != lastSupplyTime) {
            this.lastSupplyTime = lastSupplyTime;
            this.dirty = true;
        }
    }

    public boolean isStarterKitPending() {
        return starterKitPending;
    }

    public void setStarterKitPending(boolean starterKitPending) {
        if (this.starterKitPending != starterKitPending) {
            this.starterKitPending = starterKitPending;
            this.dirty = true;
        }
    }

    public boolean isHideExtractMarkers() {
        return hideExtractMarkers;
    }

    public void setHideExtractMarkers(boolean hideExtractMarkers) {
        if (this.hideExtractMarkers != hideExtractMarkers) {
            this.hideExtractMarkers = hideExtractMarkers;
            this.dirty = true;
        }
    }

    public java.util.Map<String, String> getKeybinds() {
        if (keybinds == null) {
            keybinds = new ConcurrentHashMap<>();
            keybinds.put("RELOAD", "DROP");
            keybinds.put("FIREMODE", "SWAP_HAND");
        }
        return keybinds;
    }

    public void setKeybind(String action, String key) {
        getKeybinds().put(action, key);
        this.dirty = true;
    }

    public String getKeybindForAction(String action) {
        return getKeybinds().getOrDefault(action, "");
    }

    // スキルツリー
    public java.util.Set<String> getSkills() {
        if (skills == null) skills = new java.util.LinkedHashSet<>();
        return skills;
    }

    public boolean hasSkill(String id) {
        return getSkills().contains(id);
    }

    public void addSkill(String id) {
        if (getSkills().add(id)) this.dirty = true;
    }

    /** 設備の製作のキュー (並び順。変えたら setDirty) */
    public java.util.List<com.lunar_prototype.impossbleEscapeMC.modules.craft.CraftJob> getCraftQueue(String facilityId) {
        if (craftQueues == null) craftQueues = new ConcurrentHashMap<>();
        return craftQueues.computeIfAbsent(facilityId, k -> new java.util.ArrayList<>());
    }

    // 隠れ家システム
    public java.util.Map<String, Integer> getHideoutLevels() {
        if (hideoutLevels == null) hideoutLevels = new ConcurrentHashMap<>();
        return hideoutLevels;
    }

    public int getHideoutLevel(String type) {
        return getHideoutLevels().getOrDefault(type, 0);
    }

    public void setHideoutLevel(String type, int level) {
        getHideoutLevels().put(type, level);
        this.dirty = true;
    }

    public int getHideoutBuiltVersion() {
        return hideoutBuiltVersion;
    }

    public void setHideoutBuiltVersion(int hideoutBuiltVersion) {
        if (this.hideoutBuiltVersion != hideoutBuiltVersion) {
            this.hideoutBuiltVersion = hideoutBuiltVersion;
            this.dirty = true;
        }
    }

    public int getHideoutIndex() {
        return hideoutIndex;
    }

    public void setHideoutIndex(int hideoutIndex) {
        if (this.hideoutIndex != hideoutIndex) {
            this.hideoutIndex = hideoutIndex;
            this.dirty = true;
        }
    }
}


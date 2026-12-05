package com.lunar_prototype.impossbleEscapeMC.listener;

import com.lunar_prototype.impossbleEscapeMC.api.message.Messages;
import com.lunar_prototype.impossbleEscapeMC.api.message.MessageText;

import com.lunar_prototype.impossbleEscapeMC.ai.DatapackGunnerManager;
import com.lunar_prototype.impossbleEscapeMC.ai.weapon.DatapackGunCatalog;
import com.lunar_prototype.impossbleEscapeMC.item.definition.AmmoDefinition;
import com.lunar_prototype.impossbleEscapeMC.item.datapack.DatapackAmmo;
import com.lunar_prototype.impossbleEscapeMC.item.datapack.DatapackGunCondition;
import com.lunar_prototype.impossbleEscapeMC.item.factory.ItemFactory;
import com.lunar_prototype.impossbleEscapeMC.item.registry.ItemRegistry;
import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Objects;

/**
 * データパック銃のリロードに弾を使わせる (データパックを書き換えずに)。
 * <ul>
 *   <li>データパックの「リロードに弾が要る」設定を有効にし、口径の合う弾を持っているプレイヤーにだけ毎tick ENOUGH_AMMO を付ける
 *       (データパックはこのタグがある時だけリロードを始める。弾アイテムを調べるデータパック側の関数は空のため、プラグインが代わりに付ける)</li>
 *   <li>リロードで弾数が増えたら、そのぶんインベントリの弾を消費する。足りなければ弾数を持っていたぶんまで下げる。
 *       別の種類の弾を込める時は、残っていた弾をインベントリに戻してマガジンごと入れ替える (プラグイン銃と同じ)</li>
 *   <li>弾の種類は、インベントリにいちばん多くある物 (プラグイン銃と同じ)</li>
 * </ul>
 * 弾が定義されていない口径の銃は、今までどおり弾無しでリロードできる。SCAVの銃 (FakePlayer) はプラグインが装填するため対象外。
 * プラグインのタスクはデータパックの tick より先に動くため、付けたタグはそのtickのデータパックの判定に間に合う
 */
public final class DatapackAmmoTracker implements Runnable, Listener {

    private static final String ENOUGH_AMMO_TAG = "ENOUGH_AMMO";
    private static final String UPDATE_NAME_TAG = "toisarm.update_item_name";
    /** リロードに割り当てたキー (データパックのプレイヤー設定。1 ならそのキーがリロード) */
    private static final String KEYBIND_SWAP = "toisarm.settings.keybind.swap";
    private static final String KEYBIND_DROP = "toisarm.settings.keybind.drop";
    private static final int KEYBIND_RELOAD = 1;
    private static final String SETTING_HOLDER = "#toisarm.settings.reload_requires_ammo";
    private static final String SETTING_OBJECTIVE = "_";
    private static final int SETTING_REFRESH_TICKS = 100;
    private static final int CONDITION_DISPLAY_REFRESH_TICKS = 20;
    private static final String[] RELOAD_TIMERS = {"toisarm.timer.reload", "toisarm.timer.empty_reload", "toisarm.timer.reload_loop"};

    /** 前のtickに見た、手に持った銃の弾数 */
    private record Seen(String instanceId, int rounds, boolean reloading, int capacity) {
    }

    private final Map<UUID, Seen> seen = new HashMap<>();
    private static final String AIM_INPUT = "toisarm.input.lclick";
    private record AimedGun(UUID world, int slot, String instance, Integer tint, int tick) {}
    private final Map<UUID, AimedGun> aimed = new HashMap<>();

    /** データパックの処理後に、同じ銃の塗装変更・1tickだけの空欄で消されたADS入力を引き継ぐ。 */
    @EventHandler
    public void onTickEnd(ServerTickEndEvent event) {
        int now = event.getTickNumber();
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            AimedGun last = aimed.get(id);
            boolean aiming = player.getScoreboardTags().contains(AIM_INPUT);
            if (last == null && !aiming) continue;
            if (player.isDead() || DatapackGunnerManager.isGunner(player)) {
                aimed.remove(id);
                continue;
            }
            var inventory = player.getInventory();
            ItemStack gun = inventory.getItemInMainHand();
            UUID world = player.getWorld().getUID();
            int slot = inventory.getHeldItemSlot();
            if (gun.getType().isAir() && last != null && now - last.tick() == 1 && world.equals(last.world())) continue;
            String instance = DatapackAmmo.instanceId(gun);
            if (instance == null) {
                aimed.remove(id);
                continue;
            }
            var dye = gun.getData(DataComponentTypes.DYED_COLOR);
            Integer tint = dye == null ? null : dye.color().asRGB();
            if (!aiming && last != null && world.equals(last.world()) && slot == last.slot()
                    && instance.equals(last.instance()) && (now - last.tick() == 2
                    || !Objects.equals(tint, last.tint()))
                    && score(player, "toisarm.animation_id", -1) == 8) {
                aiming = player.addScoreboardTag(AIM_INPUT);
            }
            if (aiming) aimed.put(id, new AimedGun(world, slot, instance, tint, now));
            else aimed.remove(id);
        }
    }

    private int tick;

    @Override
    public void run() {
        boolean refreshStoredDisplays = tick % CONDITION_DISPLAY_REFRESH_TICKS == 0;
        if (tick++ % SETTING_REFRESH_TICKS == 0) enableAmmoRequirement();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (DatapackGunnerManager.isGunner(player)) {
                player.addScoreboardTag(ENOUGH_AMMO_TAG);
                continue;
            }
            var inventory = player.getInventory();
            ItemStack offhand = inventory.getItemInOffHand();
            if (!offhand.getType().isAir() && DatapackGunCatalog.gunIdOf(offhand) != null
                    && Bukkit.getEntity(DatapackWorkEntityGuard.WORK_UUID) == null) {
                // GUIなどから直接オフハンドに置かれた場合も、失敗する swap_items より先に戻す。
                ItemStack main = inventory.getItemInMainHand().clone();
                inventory.setItemInMainHand(offhand.clone());
                inventory.setItemInOffHand(main);
                signalSwap(player);
            }
            if (refreshStoredDisplays && DatapackAmmo.nativeMagazine()) {
                for (int slot = 0; slot < inventory.getSize(); slot++) {
                    ItemStack stack = inventory.getItem(slot);
                    String ammoId = DatapackAmmo.ammoIdOf(stack);
                    if (ammoId == null) continue;
                    ItemStack tagged = DatapackAmmo.tagAmmo(stack, ItemRegistry.getAmmo(ammoId));
                    if (tagged != stack) inventory.setItem(slot, tagged);
                }
            }
            update(player);
            if (refreshStoredDisplays) syncStoredGunDisplays(player);
        }
    }

    /** 手から離れた銃だけ耐久バーと説明文を更新する。選択中の銃は Toi の持ち替え判定にかかる。 */
    private static void syncStoredGunDisplays(Player player) {
        ItemStack[] storage = player.getInventory().getStorageContents();
        int heldSlot = player.getInventory().getHeldItemSlot();
        for (int slot = 0; slot < storage.length; slot++) {
            if (slot == heldSlot || DatapackGunCatalog.gunIdOf(storage[slot]) == null) continue;
            ItemStack gun = DatapackGunCondition.ensure(storage[slot]);
            if (!DatapackGunCondition.displayOutdated(gun)) continue;
            player.getInventory().setItem(slot, DatapackGunCondition.syncDisplay(gun));
        }
    }

    private void update(Player player) {
        UUID id = player.getUniqueId();
        ItemStack gun = player.getInventory().getItemInMainHand();
        String gunId = DatapackGunCatalog.gunIdOf(gun);
        if (gunId == null) {
            seen.remove(id);
            return;
        }
        ItemStack conditioned = DatapackAmmo.withInstanceId(DatapackGunCondition.ensure(gun));
        String caliber = DatapackAmmo.caliberOf(gunId);
        conditioned = DatapackAmmo.migrateMagazine(conditioned, caliber);
        if (conditioned != gun) {
            gun = conditioned;
            player.getInventory().setItemInMainHand(gun);
        }
        boolean limited = DatapackAmmo.hasAmmoFor(caliber);
        String instanceId = DatapackAmmo.instanceId(gun);

        int rounds = rounds(gun);
        int capacity = score(player, "toisarm.state.ammo_capacity", -1);
        Seen previous = seen.get(id);
        // 同じ1丁を持ち続けている時だけ見る (同じ種類の別の銃に持ち替えた差を、リロードや付け替えと取り違えない)
        boolean sameGun = previous != null && previous.instanceId().equals(instanceId);
        if (!DatapackAmmo.nativeMagazine() && limited && sameGun && previous.reloading() && rounds > previous.rounds()) {
            gun = loadFromInventory(player, gun, caliber, previous.rounds(), rounds - previous.rounds());
            rounds = rounds(gun);
        }
        // 小さいマガジンに付け替えた: データパックが弾数を新しい容量まで切り詰めるため、あふれたぶんを弾として手元に戻す
        boolean smallerMagazine = limited && sameGun && capacity > 0 && previous.capacity() > capacity
                && rounds < previous.rounds();
        if (DatapackAmmo.nativeMagazine()) {
            ItemStack trimmed = DatapackAmmo.trimMagazine(gun, (ammo, count) -> {
                if (smallerMagazine) giveRounds(player, ammo, count);
            });
            if (trimmed != gun) {
                gun = trimmed;
                player.getInventory().setItemInMainHand(gun);
            }
        } else if (smallerMagazine) {
            refund(player, gun, caliber, previous.rounds() - rounds);
        }

        // データパックは発砲スコアを tick 末尾で消すため、実際の弾数減少を見る。
        // リロード中と容量変更時を除き、連射で1tickに複数発出ても弾数ぶん消耗させる。
        int shots = sameGun && !previous.reloading() && !reloading(player)
                && previous.capacity() == capacity
                ? Math.max(0, previous.rounds() - rounds) : 0;
        if (shots > 0) {
            boolean wasJammed = DatapackGunCondition.isJammed(gun);
            int beforeDurability = DatapackGunCondition.durability(gun);
            gun = DatapackGunCondition.afterShots(gun, shots);
            player.getInventory().setItemInMainHand(gun);
            if (!wasJammed && DatapackGunCondition.isJammed(gun)) {
                gun = beginCocking(player, gun);
                Messages.actionBar(player, "iem.combat.datapackammotracker.update.notice_001", MessageText.of("iem.combat.datapackammotracker.update.notice_001", MessageText.payload(MessageText.of("iem.combat.datapackammotracker.update.notice_001.text_01", DatapackGunCondition.durability(gun), DatapackGunCondition.MAX_DURABILITY).color(NamedTextColor.RED))));
            } else if (DatapackGunCondition.durability(gun) != beforeDurability) {
                Messages.actionBar(player, "iem.combat.datapackammotracker.update.notice_002", MessageText.of("iem.combat.datapackammotracker.update.notice_002", MessageText.payload(MessageText.of("iem.combat.datapackammotracker.update.notice_002.text_01", DatapackGunCondition.durability(gun), DatapackGunCondition.MAX_DURABILITY).color(NamedTextColor.GRAY))));
            }
        }
        if (DatapackGunCondition.isJammed(gun)) {
            gun = maintainCocking(player, gun);
        }
        rounds = rounds(gun);

        boolean hasAmmo = !limited || !DatapackAmmo.findAmmo(player, caliber).isEmpty();
        if (hasAmmo) {
            player.addScoreboardTag(ENOUGH_AMMO_TAG);
        } else {
            player.removeScoreboardTag(ENOUGH_AMMO_TAG);
        }
        seen.put(id, new Seen(instanceId, rounds, reloading(player), capacity));
    }

    /** データパック既存のボルト操作タイマーを使い、薬室の状態もアイテムへ反映する。 */
    private static ItemStack beginCocking(Player player, ItemStack gun) {
        setScore(player, "toisarm.shootable", 0);
        setScore(player, "toisarm.chamber", 0);
        ItemStack updated = DatapackAmmo.withChamber(gun, 0);
        player.getInventory().setItemInMainHand(updated);
        if (score(player, "toisarm.ammo_remaining", 0) > 0) {
            int ticks = Math.max(10, score(player, "toisarm.state.bolt_action", 10));
            setScore(player, "toisarm.timer.bolt_action", ticks);
        }
        return updated;
    }

    private static ItemStack maintainCocking(Player player, ItemStack gun) {
        int bolt = score(player, "toisarm.timer.bolt_action", -1);
        int chamber = score(player, "toisarm.chamber", 0);
        if (bolt < 0 && chamber == 1 && DatapackAmmo.chambered(gun)) {
            ItemStack cleared = DatapackGunCondition.clearJam(gun);
            player.getInventory().setItemInMainHand(cleared);
            Messages.actionBar(player, "iem.combat.datapackammotracker.maintaincocking.notice_001", MessageText.of("iem.combat.datapackammotracker.maintaincocking.notice_001", MessageText.payload(MessageText.of("iem.combat.datapackammotracker.maintaincocking.notice_001.text_01").color(NamedTextColor.GREEN))));
            return cleared;
        }
        setScore(player, "toisarm.shootable", 0);
        if (bolt < 0 && score(player, "toisarm.ammo_remaining", 0) > 0 && !reloading(player)) {
            return beginCocking(player, gun);
        }
        return gun;
    }

    /**
     * リロードで増えた弾を、インベントリの弾から込める。込めた後の銃を手に持たせて返す
     *
     * @param before リロード前の弾数 (マガジン + 薬室)
     * @param added  データパックが増やした弾数
     */
    private ItemStack loadFromInventory(Player player, ItemStack gun, String caliber, int before, int added) {
        Map<String, List<ItemStack>> pool = DatapackAmmo.findAmmo(player, caliber);
        String ammoId = null;
        int available = 0;
        for (Map.Entry<String, List<ItemStack>> entry : pool.entrySet()) {
            int count = entry.getValue().stream().mapToInt(ItemStack::getAmount).sum();
            if (count > available) {
                available = count;
                ammoId = entry.getKey();
            }
        }

        String loaded = DatapackAmmo.loadedAmmoId(gun);
        int kept = before;
        int needed = added;
        if (ammoId != null && loaded != null && !loaded.equals(ammoId) && before > 0) {
            // 別の種類を込める: 残っていた弾を戻し、全部を新しい弾で込め直す
            giveRounds(player, loaded, before);
            kept = 0;
            needed = before + added;
        }
        int taken = ammoId == null ? 0 : take(pool.get(ammoId), Math.min(needed, available));

        int total = kept + taken;
        int chamber = DatapackAmmo.chambered(gun) ? 1 : 0;
        int magazine = Math.max(0, total - chamber);
        ItemStack updated = DatapackAmmo.withMagazine(gun, magazine, ammoId != null ? ammoId : loaded);
        player.getInventory().setItemInMainHand(updated);
        setScore(player, "toisarm.ammo_remaining", magazine);
        player.addScoreboardTag(UPDATE_NAME_TAG);
        return updated;
    }

    /** 込めていた種類の弾を戻す (種類が分からない銃は、その口径の基準弾) */
    private static void refund(Player player, ItemStack gun, String caliber, int count) {
        String ammoId = DatapackAmmo.loadedAmmoId(gun);
        if (ammoId == null) {
            AmmoDefinition reference = ItemRegistry.getReferenceAmmoForCaliber(caliber);
            if (reference == null) return;
            ammoId = reference.id;
        }
        giveRounds(player, ammoId, count);
    }

    private static int take(List<ItemStack> stacks, int amount) {
        int taken = 0;
        for (ItemStack stack : stacks) {
            if (taken >= amount) break;
            int use = Math.min(stack.getAmount(), amount - taken);
            stack.setAmount(stack.getAmount() - use);
            taken += use;
        }
        return taken;
    }

    private static void giveRounds(Player player, String ammoId, int count) {
        AmmoDefinition ammo = ItemRegistry.getAmmo(ammoId);
        if (ammo == null) return;
        while (count > 0) {
            ItemStack stack = ItemFactory.create(ammoId);
            if (stack == null) return;
            int amount = Math.min(count, stack.getMaxStackSize());
            stack.setAmount(amount);
            player.getInventory().addItem(stack).forEach((i, drop) -> player.getWorld().dropItemNaturally(player.getLocation(), drop));
            count -= amount;
        }
    }

    private static int rounds(ItemStack gun) {
        return DatapackAmmo.magazine(gun) + (DatapackAmmo.chambered(gun) ? 1 : 0);
    }

    private static boolean reloading(Player player) {
        for (String timer : RELOAD_TIMERS) {
            if (score(player, timer, -1) >= 0) return true;
        }
        return false;
    }

    private static int score(Player player, String objectiveName, int fallback) {
        Objective objective = Bukkit.getScoreboardManager().getMainScoreboard().getObjective(objectiveName);
        if (objective == null) return fallback;
        Score score = objective.getScore(player.getName());
        return score.isScoreSet() ? score.getScore() : fallback;
    }

    private static void setScore(Player player, String objectiveName, int value) {
        Objective objective = Bukkit.getScoreboardManager().getMainScoreboard().getObjective(objectiveName);
        if (objective != null) objective.getScore(player.getName()).setScore(value);
        // データパックの状態を直接書くので、アニメーションの異常との相関を後で見られるよう記録に添える (読み取りの記録だけ)
        com.lunar_prototype.impossbleEscapeMC.diag.GunTrace.noteWrite(player, objectiveName, value);
    }

    /** データパックの「リロードに弾が要る」設定を有効にする (データパックの再読み込みで消えても戻るよう、定期的に) */
    private static void enableAmmoRequirement() {
        Objective objective = Bukkit.getScoreboardManager().getMainScoreboard().getObjective(SETTING_OBJECTIVE);
        if (objective != null) objective.getScore(SETTING_HOLDER).setScore(1);
        DatapackAmmo.clearCache();
    }

    /*
     * リロードキーを押した時: マガジンが満タンなら込めている弾を見せる (弾薬チェック)。
     * データパックは、持ち替えキー (F) を「銃がオフハンドに来た」、ドロップキー (Q) を「銃を落とした」で検知してリロードにするため、
     * 同じ操作をBukkitのイベントで受ける。どちらがリロードかはプレイヤーのデータパック設定に従う
     */

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        ItemStack gun = event.getOffHandItem();
        if (DatapackGunCatalog.gunIdOf(gun) == null || DatapackGunnerManager.isGunner(player)) return;
        // swap_items は結局両手を元に戻す。作業用 display を経由せず、同じ入力だけを渡す。
        event.setCancelled(true);
        signalSwap(player);
        if (score(player, KEYBIND_SWAP, KEYBIND_RELOAD) == KEYBIND_RELOAD) reloadPressed(player, gun);
    }

    private static void signalSwap(Player player) {
        player.addScoreboardTag("toisarm.input.swap");
        player.addScoreboardTag("toisarm.input");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        ItemStack gun = event.getItemDrop().getItemStack();
        if (DatapackGunCatalog.gunIdOf(gun) != null && score(event.getPlayer(), KEYBIND_DROP, -1) == KEYBIND_RELOAD) {
            reloadPressed(event.getPlayer(), gun);
        }
    }

    private static void reloadPressed(Player player, ItemStack gun) {
        Component message = reloadPressMessage(player, gun);
        if (message != null) Messages.actionBar(player, "iem.combat.datapackammotracker.reloadpressed.notice_001", MessageText.of("iem.combat.datapackammotracker.reloadpressed.notice_001", MessageText.payload(message)));
    }

    /**
     * リロードキーを押した時に出す文。満タンなら込めている弾と弾数を表示する。弾切れは旧版のデータパックでのみ補う。
     */
    static Component reloadPressMessage(Player player, ItemStack gun) {
        if (DatapackGunCondition.isJammed(gun)) {
            return MessageText.of("iem.combat.datapackammotracker.reloadpressmessage.support_001").color(NamedTextColor.RED);
        }
        String caliber = DatapackAmmo.caliberOf(DatapackGunCatalog.gunIdOf(gun));
        int magazine = DatapackAmmo.magazine(gun);
        boolean chambered = DatapackAmmo.chambered(gun);
        int capacity = score(player, "toisarm.state.ammo_capacity", -1);
        if (capacity > 0 && magazine >= capacity) {
            String loaded = DatapackAmmo.loadedAmmoId(gun);
            AmmoDefinition ammo = loaded != null ? ItemRegistry.getAmmo(loaded) : null;
            String name = ammo != null ? ammo.displayName : (caliber != null ? caliber + " (種類不明)" : "種類不明");
            NamedTextColor nameColor = ammo == null ? NamedTextColor.WHITE : switch (ammo.rarity) {
                case 2 -> NamedTextColor.GREEN;
                case 3 -> NamedTextColor.AQUA;
                case 4 -> NamedTextColor.LIGHT_PURPLE;
                case 5 -> NamedTextColor.GOLD;
                default -> NamedTextColor.WHITE;
            };
            String count = magazine + (chambered ? "+1" : "");
            return MessageText.of("iem.combat.datapackammotracker.reloadpressmessage.support_002").color(NamedTextColor.GRAY)
                    .append(Component.text(name, nameColor))
                    .append(MessageText.of("iem.combat.datapackammotracker.reloadpressmessage.support_003", count, DatapackGunCondition.durability(gun), DatapackGunCondition.MAX_DURABILITY).color(NamedTextColor.GRAY));
        }
        // 現行Toisは request_reload で所持弾を確認し、弾切れを自身で表示する。
        if (!DatapackAmmo.nativeMagazine() && DatapackAmmo.hasAmmoFor(caliber) && DatapackAmmo.findAmmo(player, caliber).isEmpty()) {
            return MessageText.of("iem.combat.datapackammotracker.reloadpressmessage.support_004", caliber).color(NamedTextColor.RED);
        }
        return null;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        seen.remove(id);
        aimed.remove(id);
        DatapackAmmo.forget(id);
    }
}

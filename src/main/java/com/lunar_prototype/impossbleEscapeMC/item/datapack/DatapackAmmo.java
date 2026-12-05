package com.lunar_prototype.impossbleEscapeMC.item.datapack;

import com.lunar_prototype.impossbleEscapeMC.item.definition.AmmoDefinition;
import com.lunar_prototype.impossbleEscapeMC.item.registry.ItemRegistry;

import com.lunar_prototype.impossbleEscapeMC.util.PDCKeys;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.component.CustomData;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * データパック銃 (Toi's Armory) の弾。データパックには口径 (state.ammo_type) はあるが弾の種類が無いため、
 * プラグインの弾 ({@link AmmoCatalog} の AmmoDefinition) を口径で対応させる。
 * <ul>
 *   <li>銃に込めた弾の種類は custom_data.toisarm.state に書く (データパックは持ち替えの判定で state を見ないため、
 *       書いても持ち替え扱いにならない)</li>
 *   <li>弾数はマガジン (state.ammo_remaining) と薬室 (state.chamber が 1 なら1発)</li>
 * </ul>
 */
public final class DatapackAmmo {

    /** 込めた弾の種類 (custom_data.toisarm.state の中) */
    private static final String LOADED_AMMO_KEY = "iemc_loaded_ammo";
    /** 銃1丁ごとのID (同じ種類の銃を入れ替えた時と、同じ銃のマガジンを付け替えた時を見分ける) */
    private static final String INSTANCE_ID_KEY = "iemc_id";
    /** データパックとプラグインで書き方が違う口径 (大文字小文字の違いは同じとみなす) */
    private static final Map<String, String> CALIBER_ALIASES = Map.of("12ga", "12x70mm");
    /** 撃った弾がこのtick以内に当たった時、撃った時の弾の種類を使う */
    private static final int SHOT_MEMORY_TICKS = 200;

    private record Shot(String ammoId, int tick) {
    }

    private static final Map<String, String> caliberCache = new ConcurrentHashMap<>();
    private static final Map<UUID, Shot> lastShots = new ConcurrentHashMap<>();

    private DatapackAmmo() {
    }

    /** データパック銃の口径を、プラグインの弾の書き方で返す。分からなければnull */
    public static String caliberOf(String gunId) {
        if (gunId == null) return null;
        String cached = caliberCache.get(gunId);
        if (cached != null) return cached.isEmpty() ? null : cached;
        String raw = ((CraftServer) Bukkit.getServer()).getServer().getCommandStorage()
                .get(Identifier.fromNamespaceAndPath("toisarm", "data")).getListOrEmpty("gun").compoundStream()
                .filter(g -> gunId.equals(g.getStringOr("id", "")))
                .findFirst()
                .map(g -> g.getCompoundOrEmpty("state"))
                .map(state -> state.getStringOr("caliber", state.getStringOr("ammo_type", "")))
                .orElse("");
        String caliber = raw.isEmpty() ? "" : CALIBER_ALIASES.getOrDefault(raw.toLowerCase(java.util.Locale.ROOT), raw);
        caliberCache.put(gunId, caliber);
        return caliber.isEmpty() ? null : caliber;
    }

    private static boolean nativeMagazine;
    private static final Map<String, Integer> modelSlots = new HashMap<>();

    public static int expectedModelStrings(String gunId, int fallback) {
        return modelSlots.getOrDefault(gunId, fallback);
    }

    public static boolean nativeMagazine() {
        return nativeMagazine;
    }

    /** 登録済みの弾だけを変換する。収納から出した旧スタックも同じ形に揃える。 */
    public static ItemStack tagAmmo(ItemStack item, AmmoDefinition ammo) {
        String caliber = upstreamCaliber(ammo);
        var original = CraftItemStack.unwrap(item);
        CompoundTag existing = original.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).getUnsafe().getCompoundOrEmpty("toisarm");
        if (ammo.id.equals(existing.getStringOr("id", "")) && caliber.equals(existing.getStringOr("caliber", ""))) return item;
        var nms = original.copy();
        CompoundTag root = nms.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag tag = root.getCompoundOrEmpty("toisarm");
        tag.putString("type", "ammo");
        tag.putString("id", ammo.id);
        tag.putString("caliber", caliber);
        root.put("toisarm", tag);
        nms.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        return CraftItemStack.asBukkitCopy(nms);
    }

    private static String upstreamCaliber(AmmoDefinition ammo) {
        return switch (ammo.caliber) {
            case "12x70mm" -> "12ga";
            case ".45ACP" -> ".45acp";
            default -> ammo.caliber;
        };
    }

    public static ItemStack migrateMagazine(ItemStack gun, String caliber) {
        if (!nativeMagazine || caliber == null) return gun;
        var tag = CraftItemStack.unwrap(gun).getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .getUnsafe().getCompoundOrEmpty("toisarm");
        var state = tag.getCompoundOrEmpty("state");
        int count = state.getIntOr("ammo_remaining", 0);
        if (count <= 0 || !tag.getListOrEmpty("magazine").isEmpty()) return gun;
        String ammoId = state.getStringOr(LOADED_AMMO_KEY, "");
        if (ammoId.isEmpty()) {
            var reference = ItemRegistry.getReferenceAmmoForCaliber(caliber);
            if (reference == null) return gun;
            ammoId = reference.id;
        }
        return withMagazine(gun, count, ammoId);
    }

    /** Toi は残数だけをクランプする。装填前に古い内訳の余剰も取り除く。 */
    public static ItemStack trimMagazine(ItemStack gun, java.util.function.BiConsumer<String, Integer> onExcess) {
        var tag = CraftItemStack.unwrap(gun).getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .getUnsafe().getCompoundOrEmpty("toisarm");
        int remaining = tag.getCompoundOrEmpty("state").getIntOr("ammo_remaining", -1);
        var entries = tag.getListOrEmpty("magazine");
        if (remaining < 0) return gun;
        long total = 0;
        for (int i = 0; i < entries.size(); i++) {
            total += entries.getCompoundOrEmpty(i).getIntOr("count", 0);
        }
        if (total <= remaining) return gun;
        return editGun(gun, (copy, state) -> trimEntries(copy.getListOrEmpty("magazine"), remaining, onExcess));
    }

    static void trimEntries(ListTag entries, int remaining, java.util.function.BiConsumer<String, Integer> onExcess) {
        for (int i = 0; i < entries.size();) {
            var entry = entries.getCompoundOrEmpty(i);
            int count = entry.getIntOr("count", 0);
            int keep = Math.min(count, remaining);
            if (count > keep) onExcess.accept(entry.getStringOr("id", ""), count - keep);
            remaining -= keep;
            if (keep == 0) entries.remove(i);
            else {
                entry.putInt("count", keep);
                i++;
            }
        }
    }

    /** その口径の弾がプラグインに定義されているか (無い口径の銃は、今までどおり弾無しでリロードできる) */
    public static boolean hasAmmoFor(String caliber) {
        return caliber != null && ItemRegistry.getWeakestAmmoForCaliber(caliber) != null;
    }

    /** インベントリにある、その口径の弾 (弾の種類 → スタック) */
    public static Map<String, List<ItemStack>> findAmmo(Player player, String caliber) {
        Map<String, List<ItemStack>> pool = new LinkedHashMap<>();
        for (ItemStack item : player.getInventory().getStorageContents()) {
            String id = ammoIdOf(item);
            if (id == null) continue;
            AmmoDefinition ammo = ItemRegistry.getAmmo(id);
            if (ammo != null && ammo.caliber.equalsIgnoreCase(caliber)) {
                pool.computeIfAbsent(id, k -> new java.util.ArrayList<>()).add(item);
            }
        }
        return pool;
    }

    /** 弾アイテムなら弾の種類 */
    public static String ammoIdOf(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        String id = item.getItemMeta().getPersistentDataContainer().get(PDCKeys.ITEM_ID, PDCKeys.STRING);
        return id != null && ItemRegistry.getAmmo(id) != null ? id : null;
    }

    /** マガジンの弾数 */
    public static int magazine(ItemStack gun) {
        return state(gun).getIntOr("ammo_remaining", 0);
    }

    /** 薬室に弾があるか */
    public static boolean chambered(ItemStack gun) {
        return state(gun).getIntOr("chamber", 0) == 1;
    }

    /** 込めた弾の種類。まだ込めていなければnull */
    public static String loadedAmmoId(ItemStack gun) {
        CompoundTag state = state(gun);
        String id = state.getStringOr(LOADED_AMMO_KEY, "");
        if (nativeMagazine && gun != null && !gun.getType().isAir()) {
            if (state.getIntOr("chamber", 0) == 1 && state.contains("chamber_ammo"))
                return state.getStringOr("chamber_ammo", id);
            var tag = CraftItemStack.unwrap(gun).getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).getUnsafe();
            var entries = tag.getCompoundOrEmpty("toisarm").getListOrEmpty("magazine");
            if (!entries.isEmpty()) return entries.getCompoundOrEmpty("fifo".equals(state.getStringOr("feed_order", "")) ? 0 : entries.size() - 1).getStringOr("id", id);
        }
        return id.isEmpty() ? null : id;
    }

    /** マガジンの弾数と込めた弾の種類を書き換えた銃を返す (state の他の値には触らない) */
    public static ItemStack withMagazine(ItemStack gun, int magazine, String ammoId) {
        return editGun(gun, (tag, state) -> {
            if (nativeMagazine && ammoId != null) {
                var entries = new ListTag();
                if (magazine > 0) {
                    var entry = new CompoundTag();
                    entry.putString("id", ammoId);
                    entry.putInt("count", magazine);
                    entries.add(entry);
                }
                tag.put("magazine", entries);
                if (state.getIntOr("chamber", 0) == 1 && !state.contains("chamber_ammo"))
                    state.putString("chamber_ammo", ammoId);
            }
            state.putInt("ammo_remaining", magazine);
            if (ammoId != null) state.putString(LOADED_AMMO_KEY, ammoId);
        });
    }

    /** コッキング用に、銃アイテムに記録された薬室状態を更新する。 */
    public static ItemStack withChamber(ItemStack gun, int chamber) {
        String ammo = chamber > 0 ? loadedAmmoId(gun) : null;
        return editState(gun, state -> {
            state.putInt("chamber", chamber);
            if (nativeMagazine) {
                if (ammo != null) state.putString("chamber_ammo", ammo);
                else state.remove("chamber_ammo");
            }
        });
    }

    /** 銃1丁ごとのID。まだ無ければnull */
    public static String instanceId(ItemStack gun) {
        if (gun == null || gun.getType().isAir()) return null;
        CustomData data = CraftItemStack.unwrap(gun).get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag root = data.getUnsafe();
        String id = root.getStringOr(INSTANCE_ID_KEY, "");
        if (id.isEmpty()) id = root.getCompoundOrEmpty("toisarm").getCompoundOrEmpty("state").getStringOr(INSTANCE_ID_KEY, "");
        return id.isEmpty() ? null : id;
    }

    /** 比較対象に残る場所に個体IDを置く。旧形式の銃は既存のIDを引き継ぐ。 */
    public static ItemStack withInstanceId(ItemStack gun) {
        var original = CraftItemStack.unwrap(gun);
        CustomData data = original.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        if (!data.getUnsafe().getStringOr(INSTANCE_ID_KEY, "").isEmpty()) return gun;
        CompoundTag root = data.copyTag();
        String legacy = root.getCompoundOrEmpty("toisarm").getCompoundOrEmpty("state").getStringOr(INSTANCE_ID_KEY, "");
        root.putString(INSTANCE_ID_KEY, legacy.isEmpty() ? UUID.randomUUID().toString() : legacy);
        var updated = original.copy();
        updated.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        return CraftItemStack.asBukkitCopy(updated);
    }

    static ItemStack editState(ItemStack gun, java.util.function.Consumer<CompoundTag> edit) {
        return editGun(gun, (tag, state) -> edit.accept(state));
    }

    private static ItemStack editGun(ItemStack gun, java.util.function.BiConsumer<CompoundTag, CompoundTag> edit) {
        net.minecraft.world.item.ItemStack nms = CraftItemStack.asNMSCopy(gun);
        CompoundTag root = nms.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag toisarm = root.getCompoundOrEmpty("toisarm");
        CompoundTag state = toisarm.getCompoundOrEmpty("state");
        edit.accept(toisarm, state);
        toisarm.put("state", state);
        root.put("toisarm", toisarm);
        nms.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        return CraftItemStack.asBukkitCopy(nms);
    }

    /** プレイヤーが撃った時に呼ぶ。手に持った銃に込めた弾を、その弾が当たった時のために覚える */
    public static void recordShot(Player player) {
        ItemStack gun = player.getInventory().getItemInMainHand();
        String ammoId = loadedAmmoId(gun);
        if (ammoId == null) {
            lastShots.remove(player.getUniqueId());
        } else {
            lastShots.put(player.getUniqueId(), new Shot(ammoId, Bukkit.getCurrentTick()));
        }
    }

    /** そのプレイヤーが最近撃った弾。分からなければnull */
    public static AmmoDefinition lastShotAmmo(UUID player) {
        Shot shot = lastShots.get(player);
        if (shot == null || Bukkit.getCurrentTick() - shot.tick() > SHOT_MEMORY_TICKS) return null;
        return ItemRegistry.getAmmo(shot.ammoId());
    }

    public static void forget(UUID player) {
        lastShots.remove(player);
    }

    /** データパックが再読み込みされた時 (銃の口径が変わりうる) */
    public static void clearCache() {
        caliberCache.clear();
        var storage = ((CraftServer) Bukkit.getServer()).getServer().getCommandStorage();
        var key = Identifier.fromNamespaceAndPath("toisarm", "data");
        var catalog = storage.get(key);
        nativeMagazine = !catalog.getListOrEmpty("ammo").isEmpty();
        modelSlots.clear();
        if (!nativeMagazine) return;
        catalog.getListOrEmpty("gun").compoundStream().forEach(gun ->
                modelSlots.put(gun.getStringOr("id", ""), gun.getListOrEmpty("attachment").size()));
        var entries = catalog.getListOrEmpty("ammo");
        ListTag updated = entries.copy();
        Map<String, CompoundTag> byId = new HashMap<>();
        updated.compoundStream().forEach(entry -> byId.put(entry.getStringOr("id", ""), entry));
        for (String id : ItemRegistry.getAmmoIds()) {
            AmmoDefinition ammo = ItemRegistry.getAmmo(id);
            String profile = penetrationProfile(ammo);
            // .45ACP AP のように上流と同じIDなら上流の定義そのものを使う。
            if (id.equals(profile) && byId.containsKey(id)) continue;
            CompoundTag entry = byId.get(id);
            if (entry == null) {
                entry = new CompoundTag();
                entry.putString("id", id);
                var display = new CompoundTag();
                display.putString("text", ammo.displayName);
                entry.putString("caliber", upstreamCaliber(ammo));
                entry.putString("cmd", "default");
                entry.put("display_name", display);
                updated.add(entry);
            }
            // 旧版で登録済みの弾も更新する。上流の対人性能などはコピーしない。
            ListTag modifiers = entry.getListOrEmpty("modifier").copy();
            modifiers.removeIf(tag -> tag instanceof CompoundTag m
                    && "state.bullet_penetration".equals(m.getStringOr("entry", "")));
            CompoundTag template = byId.get(profile);
            if (template != null) {
                template.getListOrEmpty("modifier").compoundStream()
                        .filter(m -> "state.bullet_penetration".equals(m.getStringOr("entry", "")))
                        .forEach(m -> modifiers.add(m.copy()));
            }
            entry.put("modifier", modifiers);
        }
        if (!entries.equals(updated)) {
            CompoundTag result = catalog.copy();
            result.put("ammo", updated);
            storage.set(key, result);
        }
    }

    /** 遮蔽物への効果は弾種で指定し、防具のクラスとは独立させる。12ゲージは全種散弾。 */
    private static String penetrationProfile(AmmoDefinition ammo) {
        String prefix = switch (ammo.caliber) {
            case "5.45x39mm" -> "5.45";
            case "5.56x45mm" -> "5.56";
            case "7.62x51mm" -> "7.62";
            case "7.62x54mmR" -> "7.62x54r";
            case "9x39mm" -> "9x39";
            case "9x19mm" -> "9x19";
            case ".45ACP" -> "45acp";
            default -> "";
        };
        if ("12x70mm".equals(ammo.caliber)) return "12ga_buckshot";
        if (prefix.isEmpty()) return "";
        boolean ap = switch (ammo.id) {
            case "545x39_pp", "545x39_bs", "545x39_7n55",
                 "556x45_m855", "556x45_m855a2", "556x45_lancer",
                 "762x51_m80a2", "762x51_lancer", "762x54r_7n44", "762x54r_7n58",
                 "9x39_sp6", "9x39_7n45", "9x39_7n56",
                 "9x19_ap63", "9x19_7n21", "9x19_pbpm", "9x19_lancer",
                 "45acp_ap", "45acp_m1302", "45acp_lancer" -> true;
            default -> false;
        };
        return prefix + (ap ? "_ap" : "_standard");
    }

    static CompoundTag state(ItemStack gun) {
        if (gun == null || gun.getType().isAir()) return new CompoundTag();
        CustomData customData = CraftItemStack.unwrap(gun).get(DataComponents.CUSTOM_DATA);
        return customData == null ? new CompoundTag() : customData.copyTag().getCompoundOrEmpty("toisarm").getCompoundOrEmpty("state");
    }

    static Map<String, Integer> countByType(Map<String, List<ItemStack>> pool) {
        Map<String, Integer> counts = new HashMap<>();
        pool.forEach((id, stacks) -> counts.put(id, stacks.stream().mapToInt(ItemStack::getAmount).sum()));
        return counts;
    }
}

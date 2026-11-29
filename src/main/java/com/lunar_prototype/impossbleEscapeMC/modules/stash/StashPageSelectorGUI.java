package com.lunar_prototype.impossbleEscapeMC.modules.stash;

import com.lunar_prototype.impossbleEscapeMC.gui.GuiBackground;
import com.lunar_prototype.impossbleEscapeMC.gui.PDAGUI;
import com.lunar_prototype.impossbleEscapeMC.gui.PdaIcons;
import com.lunar_prototype.impossbleEscapeMC.gui.PdaTerminal;
import com.lunar_prototype.impossbleEscapeMC.modules.core.PlayerData;
import com.lunar_prototype.impossbleEscapeMC.modules.core.PlayerDataModule;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class StashPageSelectorGUI implements Listener {
    private static final int BACK = 33;
    private static final int[] PAGE_SLOTS = {0, 5, 9, 14, 18};
    private final Player player;
    private final JavaPlugin plugin;
    private final Inventory inventory;
    private final StashModule stashModule;
    private final PlayerData data;

    private record Section(int page, String count, boolean readable) {}

    public StashPageSelectorGUI(Player player, StashModule stashModule, JavaPlugin plugin, PlayerDataModule dataModule) {
        this.player = player;
        this.plugin = plugin;
        this.stashModule = stashModule;
        this.data = dataModule.getPlayerData(player.getUniqueId());
        List<Section> sections = new ArrayList<>(PAGE_SLOTS.length);
        for (int page = 1; page <= PAGE_SLOTS.length; page++) {
            try {
                var space = stashModule.pageSpace(data, page);
                sections.add(new Section(page, space == null ? "未開放" : space.display(), space != null));
            } catch (IOException | ClassNotFoundException | RuntimeException error) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "倉庫の空き枠を取得できませんでした: " + player.getName() + " 区画 " + page, error);
                sections.add(new Section(page, "読込不可", false));
            }
        }
        inventory = Bukkit.createInventory(null, 36,
                PdaTerminal.title(GuiBackground.TERMINAL_STASH_SELECT, "倉庫", "空き/上限", ui -> {
                    for (Section section : sections) {
                        int slot = PAGE_SLOTS[section.page() - 1];
                        var ink = section.readable() ? PdaTerminal.INK : PdaTerminal.DIM;
                        ui.label(slot, 13, "区画" + section.page(), ink);
                        String status = section.count().equals("読込不可") ? "エラー" : section.count();
                        ui.right(slot / 9, slot % 9 == 0 ? 85 : 169, status, ink);
                    }
                    ui.key(BACK, "戻る", PdaTerminal.KEY);
                }));
        for (Section section : sections) {
            inventory.setItem(PAGE_SLOTS[section.page() - 1],
                    icon(Material.CHEST, "stash", "区画" + section.page() + "  " + section.count(), section.readable()));
        }
        inventory.setItem(BACK, icon(Material.ARROW, "back", "PDAへ戻る", true));
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    private static ItemStack icon(Material type, String model, String name, boolean enabled) {
        ItemStack item = new ItemStack(type);
        item.editMeta(meta -> meta.displayName(Component.text(name).decoration(TextDecoration.ITALIC, false)));
        return PdaIcons.terminal(item, model, enabled);
    }

    public void open() {
        player.openInventory(inventory);
        if (!player.getOpenInventory().getTopInventory().equals(inventory)) HandlerList.unregisterAll(this);
    }

    static int pageAt(int slot) {
        if (slot < 0 || slot >= 27) return 0;
        int page = slot / 9 * 2 + (slot % 9 < 5 ? 1 : 2);
        return page <= PAGE_SLOTS.length ? page : 0;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!event.getInventory().equals(inventory)) return;
        event.setCancelled(true);
        if (event.isShiftClick() || !(event.isLeftClick() || event.isRightClick())) return;

        int slot = event.getRawSlot();
        int page = pageAt(slot);
        boolean back = slot >= BACK && slot < inventory.getSize();
        if (page == 0 && !back) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.getOpenInventory().getTopInventory().equals(inventory)) return;
            if (back) {
                new PDAGUI(player).open();
            } else if (page <= stashModule.getMaxUnlockedPage(data.getStashLevel())) {
                stashModule.openStash(player, page);
            }
        });
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getInventory().equals(inventory) && event.getRawSlots().stream().anyMatch(slot -> slot < inventory.getSize())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getInventory().equals(inventory)) HandlerList.unregisterAll(this);
    }
}

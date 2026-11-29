package com.lunar_prototype.impossbleEscapeMC.modules.stash;

import com.lunar_prototype.impossbleEscapeMC.gui.InventoryPanel;
import com.lunar_prototype.impossbleEscapeMC.gui.OpenTitle;
import org.bukkit.plugin.java.JavaPlugin;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;

public class StashGUI implements Listener {
    private final JavaPlugin plugin;
    private final com.lunar_prototype.impossbleEscapeMC.loot.LootBackpackOverlayListener overlay;
    private final Player player;
    private final Inventory inventory;
    private final int page;
    private final StashModule module;
    private final String pageCounter;
    private InventoryPanel.Bag displayedBag;
    private int displayedFree;
    private boolean refreshPending;

    public StashGUI(Player player, Inventory inventory, int page, StashModule module, JavaPlugin plugin,
                    com.lunar_prototype.impossbleEscapeMC.loot.LootBackpackOverlayListener overlay,
                    String pageCounter) {
        this.pageCounter = pageCounter;
        this.displayedFree = StashModule.freeSlots(inventory.getSize(), inventory);
        this.plugin = plugin;
        this.overlay = overlay;
        this.player = player;
        this.inventory = inventory;
        this.page = page;
        this.module = module;
    }

    public void open() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        player.openInventory(inventory);
        // オフハンドにバックパックがあれば、ルート漁りと同じオーバーレイで持ち物の段に中身を出す。
        // openInventory の後 (InventoryOpenEvent でカーソルのアイテムが持ち物へ戻った後) に始める
        if (player.getOpenInventory().getTopInventory().equals(inventory)) {
            if (overlay != null) overlay.beginSession(player, inventory, this::title);
        } else {
            HandlerList.unregisterAll(this);
        }
    }

    private Component title(InventoryPanel.Bag bag) {
        displayedBag = bag;
        displayedFree = StashModule.freeSlots(inventory.getSize(), inventory);
        return StashModule.pageTitle(inventory.getSize(), pageCounter, displayedFree, bag);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getInventory().equals(inventory)) queueCapacityRefresh();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getInventory().equals(inventory)) queueCapacityRefresh();
    }

    private void queueCapacityRefresh() {
        if (refreshPending) return;
        refreshPending = true;
        Bukkit.getScheduler().runTask(plugin, () -> {
            refreshPending = false;
            if (player.getOpenInventory().getTopInventory().equals(inventory)
                    && displayedFree != StashModule.freeSlots(inventory.getSize(), inventory)) {
                OpenTitle.set(player, title(displayedBag));
            }
        });
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getInventory().equals(inventory)) {
            module.saveStash(player, page, inventory);
            HandlerList.unregisterAll(this);
        }
    }
}

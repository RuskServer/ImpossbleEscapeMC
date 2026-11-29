package com.lunar_prototype.impossbleEscapeMC.modules.stash;

import com.lunar_prototype.impossbleEscapeMC.core.di.annotations.Inject;
import com.lunar_prototype.impossbleEscapeMC.core.di.annotations.Service;

import com.lunar_prototype.impossbleEscapeMC.api.message.Messages;
import com.lunar_prototype.impossbleEscapeMC.api.message.MessageText;

import com.lunar_prototype.impossbleEscapeMC.core.IModule;
import com.lunar_prototype.impossbleEscapeMC.core.ServiceContainer;
import com.lunar_prototype.impossbleEscapeMC.gui.GuiBackground;
import com.lunar_prototype.impossbleEscapeMC.gui.InventoryPanel;
import com.lunar_prototype.impossbleEscapeMC.gui.PdaTerminal;
import com.lunar_prototype.impossbleEscapeMC.modules.core.PlayerData;
import com.lunar_prototype.impossbleEscapeMC.modules.core.PlayerDataModule;
import com.lunar_prototype.impossbleEscapeMC.util.SerializationUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;

@Service
public class StashModule implements IModule {
    @Inject
    public StashModule(PlayerDataModule dataModule, org.bukkit.plugin.java.JavaPlugin plugin,
            com.lunar_prototype.impossbleEscapeMC.loot.LootBackpackOverlayListener overlay) {
        this.dataModule = dataModule;
        this.plugin = plugin;
        this.overlay = overlay;
    }

    private final PlayerDataModule dataModule;
    private final org.bukkit.plugin.java.JavaPlugin plugin;
    private final com.lunar_prototype.impossbleEscapeMC.loot.LootBackpackOverlayListener overlay;

    @Override
    public void onEnable(ServiceContainer container) {
    }

    @Override
    public void onDisable() {
        //PlayerDataModule handles saving via onQuit and auto-save
    }

    public void openStash(Player player, int page) {
        PlayerData data = dataModule.getPlayerData(player.getUniqueId());
        int rows = getRows(data.getStashLevel(), page);
        
        if (rows == 0) {
            Messages.chat(player, "iem.inventory.stashmodule.openstash.notice_001", MessageText.of("iem.inventory.stashmodule.openstash.notice_001", MessageText.payload(MessageText.of("iem.inventory.stashmodule.openstash.notice_001.text_01"))));
            return;
        }

        String counter = page + "/" + getMaxUnlockedPage(data.getStashLevel());
        Inventory inventory;
        try {
            Inventory saved = loadPage(data, page);
            int capacity = pageCapacity(rows, saved);
            Component title = pageTitle(capacity, counter, freeSlots(capacity, saved), null);
            inventory = Bukkit.createInventory(null, capacity, title);
            if (saved != null) {
                for (int i = 0; i < saved.getSize(); i++) inventory.setItem(i, saved.getItem(i));
            }
        } catch (IOException | ClassNotFoundException | RuntimeException e) {
            // 読めないページを空で上書きしない。
            plugin.getLogger().log(java.util.logging.Level.WARNING, "スタッシュのページを読めませんでした: " + player.getName() + " ページ " + page, e);
            Messages.chat(player, "iem.inventory.stashmodule.openstash.notice_002", MessageText.of("iem.inventory.stashmodule.openstash.notice_002", MessageText.payload(MessageText.of("iem.inventory.stashmodule.openstash.notice_002.text_01", page).color(net.kyori.adventure.text.format.NamedTextColor.RED))));
            return;
        }
        new StashGUI(player, inventory, page, this, plugin, overlay, counter).open();
    }

    record PageSpace(int free, int capacity) {
        String display() { return free + "/" + capacity; }
    }

    PageSpace pageSpace(PlayerData data, int page) throws IOException, ClassNotFoundException {
        int rows = getRows(data.getStashLevel(), page);
        if (rows == 0) return null;
        Inventory saved = loadPage(data, page);
        int capacity = pageCapacity(rows, saved);
        return new PageSpace(freeSlots(capacity, saved), capacity);
    }

    private Inventory loadPage(PlayerData data, int page) throws IOException, ClassNotFoundException {
        String serialized = data.getStashPages().get(page);
        return serialized == null ? null : SerializationUtil.deserializeInventory(serialized, Component.empty());
    }

    static int pageCapacity(int rows, Inventory saved) {
        // 旧バージョンに保存された54枠も維持する。
        return Math.max(rows * 9, saved == null ? 0 : saved.getSize());
    }

    static int freeSlots(int capacity, Inventory inventory) {
        if (inventory == null) return capacity;
        for (ItemStack item : inventory.getContents()) {
            if (item != null && !item.getType().isAir()) capacity--;
        }
        return capacity;
    }

    static Component pageTitle(int capacity, String counter, int free, InventoryPanel.Bag bag) {
        GuiBackground background = capacity == 54 ? GuiBackground.TERMINAL_STASH_6 : GuiBackground.TERMINAL_STASH_3;
        return PdaTerminal.title(background, "倉庫", counter, bag,
                ui -> ui.headerLabel(83, "空き " + free + "/" + capacity));
    }

    public void saveStash(Player player, int page, Inventory inventory) {
        PlayerData data = dataModule.getPlayerData(player.getUniqueId());
        try {
            String serialized = SerializationUtil.serializeInventory(inventory);
            data.setStashPage(page, serialized);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /** 開放するページ (添字 = スタッシュのレベル)。Lv1=1, Lv2=2, Lv3=3,4, Lv4=5 */
    private static final int[] MAX_PAGE = {0, 1, 2, 4, 5};
    /** 1 ページの行数 (27 枠) */
    private static final int PAGE_ROWS = 3;

    public int getRows(int stashLevel, int page) {
        if (page < 1 || page > getMaxUnlockedPage(stashLevel)) return 0;
        return PAGE_ROWS;
    }
    
    public int getMaxUnlockedPage(int stashLevel) {
        int level = Math.max(0, Math.min(stashLevel, MAX_PAGE.length - 1));
        return MAX_PAGE[level];
    }
}

package com.lunar_prototype.impossbleEscapeMC.modules.party;

import com.lunar_prototype.impossbleEscapeMC.gui.OpenTitle;
import com.lunar_prototype.impossbleEscapeMC.gui.PdaIcons;
import com.lunar_prototype.impossbleEscapeMC.gui.PdaTerminal;
import com.lunar_prototype.impossbleEscapeMC.util.FontWidths;
import org.bukkit.plugin.java.JavaPlugin;
import com.lunar_prototype.impossbleEscapeMC.gui.GuiBackground;
import com.lunar_prototype.impossbleEscapeMC.gui.PDAGUI;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * PDAのパーティー画面。パーティーの作成・招待・参加/拒否・メンバー管理・脱退/解散をGUIで行う
 */
public class PartyGUI implements Listener {

    private static final int[] MEMBER_SLOTS = {0, 5, 9, 14, 18, 23, 27};
    private static final int CREATE_SLOT = 0;
    private static final int PENDING_INVITE_SLOT = 9;
    /** 脱退・解散の確認クリックの受付時間 */
    private static final long CONFIRM_WINDOW_MS = 3000;

    private final JavaPlugin plugin;
    private final Player player;
    private final PartyModule manager;
    private Inventory inventory;
    private int revision;
    private Party displayedParty;
    private boolean displayedLeader;
    /** メンバー表示スロット → メンバー */
    private final Map<Integer, UUID> memberBySlot = new HashMap<>();
    private long leaveConfirmUntil = 0;

    public PartyGUI(Player player, PartyModule manager, JavaPlugin plugin) {
        this.player = player;
        this.manager = manager;
        this.plugin = plugin;
    }

    public void open() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        refresh();
    }

    private void refresh() {
        revision++;
        Party party = manager.getParty(player.getUniqueId());
        boolean isLeader = party != null && party.isLeader(player.getUniqueId());
        if (party != displayedParty || isLeader != displayedLeader) leaveConfirmUntil = 0;
        displayedParty = party;
        displayedLeader = isLeader;
        List<UUID> members = new ArrayList<>();
        if (party != null) {
            members.add(party.getLeader());
            for (UUID member : party.getMembers()) {
                if (!member.equals(party.getLeader())) members.add(member);
            }
        }

        boolean expanded = members.size() > 4;
        int footer = expanded ? 36 : 18;
        int size = footer + 9;
        UUID inviterId = party == null ? manager.getPendingInviter(player.getUniqueId()) : null;
        Player inviter = inviterId == null ? null : Bukkit.getPlayer(inviterId);
        boolean confirming = party != null && System.currentTimeMillis() < leaveConfirmUntil;
        GuiBackground background = party == null ? GuiBackground.TERMINAL_PARTY_SOLO
                : expanded ? GuiBackground.TERMINAL_PARTY_LARGE : GuiBackground.TERMINAL_PARTY;
        Component title = PdaTerminal.title(background, "パーティー",
                party == null ? "未所属" : members.size() + "人", ui -> {
            if (party == null) {
                ui.label(CREATE_SLOT, 18, "パーティーを作成", PdaTerminal.INK);
                ui.label(PENDING_INVITE_SLOT, 18, "受信した招待", inviter == null ? PdaTerminal.DIM : PdaTerminal.INK);
                ui.right(1, 167, inviter == null ? "なし" : FontWidths.truncate(inviter.getName(), 76), PdaTerminal.DIM);
            } else {
                for (int i = 0; i < members.size() && i < MEMBER_SLOTS.length; i++) {
                    OfflinePlayer member = Bukkit.getOfflinePlayer(members.get(i));
                    String name = member.getName() == null ? "Unknown" : member.getName();
                    int slot = MEMBER_SLOTS[i];
                    ui.label(slot, 18, FontWidths.truncate(name, i == 0 ? 49 : 51),
                            i == 0 ? PdaTerminal.PRIMARY : PdaTerminal.INK);
                    if (i == 0) ui.right(0, 86, "長", PdaTerminal.DIM);
                }
                if (members.size() > MEMBER_SLOTS.length)
                    ui.label(32, 18, "+" + (members.size() - MEMBER_SLOTS.length) + "人", PdaTerminal.DIM);
                ui.key(footer + 3, confirming ? "確定" : isLeader ? "解散" : "脱退", PdaTerminal.DANGER);
            }
            ui.key(footer, "招待", party == null || isLeader ? PdaTerminal.KEY : PdaTerminal.DIM);
            ui.key(footer + 6, "戻る", PdaTerminal.KEY);
        });
        boolean reopen = inventory == null || inventory.getSize() != size;
        if (reopen) inventory = Bukkit.createInventory(null, size, title);
        else inventory.clear();
        memberBySlot.clear();
        if (party == null) {
            setupNoParty(inviter, footer);
        } else {
            setupParty(party, members, isLeader, confirming, footer);
        }
        inventory.setItem(footer + 6, PdaIcons.terminal(item(Material.ARROW, text("PDAに戻る", NamedTextColor.WHITE)), "back", true));

        if (reopen) {
            player.openInventory(inventory);
            if (!player.getOpenInventory().getTopInventory().equals(inventory)) HandlerList.unregisterAll(this);
        } else {
            OpenTitle.set(player, title);
        }
    }

    private void setupNoParty(Player inviter, int footer) {
        inventory.setItem(CREATE_SLOT, PdaIcons.terminal(item(Material.WHITE_BANNER, text("パーティーを作成", NamedTextColor.GREEN),
                text("自分がリーダーのパーティーを作ります。", NamedTextColor.GRAY),
                text("クリックで作成", NamedTextColor.AQUA)), "create", true));

        if (inviter != null) {
            inventory.setItem(PENDING_INVITE_SLOT, head(inviter, text(inviter.getName() + " からの招待", NamedTextColor.YELLOW),
                    text("左クリック: 参加する", NamedTextColor.GREEN),
                    text("右クリック: 拒否する", NamedTextColor.RED)));
        } else {
            inventory.setItem(PENDING_INVITE_SLOT, PdaIcons.terminal(item(Material.PAPER,
                    text("招待は届いていません", NamedTextColor.GRAY)), "invite_none", true));
        }

        inventory.setItem(footer, PdaIcons.terminal(item(Material.WRITABLE_BOOK, text("プレイヤーを招待", NamedTextColor.AQUA),
                text("招待するとパーティーが作られ、あなたがリーダーになります。", NamedTextColor.GRAY)), "invite", true));
    }

    private void setupParty(Party party, List<UUID> members, boolean isLeader, boolean confirming, int footer) {
        for (int i = 0; i < members.size() && i < MEMBER_SLOTS.length; i++) {
            UUID memberId = members.get(i);
            memberBySlot.put(MEMBER_SLOTS[i], memberId);
            inventory.setItem(MEMBER_SLOTS[i], memberHead(party, memberId, isLeader));
        }
        if (members.size() > MEMBER_SLOTS.length) {
            inventory.setItem(32, PdaIcons.of(item(Material.PAPER,
                    text("ほか " + (members.size() - MEMBER_SLOTS.length) + " 人", NamedTextColor.GRAY)), "more"));
        }

        inventory.setItem(footer, PdaIcons.terminal(item(Material.WRITABLE_BOOK, text("プレイヤーを招待", NamedTextColor.AQUA),
                isLeader ? text("クリックで招待する相手を選ぶ", NamedTextColor.AQUA)
                        : text("リーダーのみが招待できます。", NamedTextColor.RED)), "invite", isLeader));
        String action = isLeader ? "パーティーを解散" : "パーティーを脱退";
        inventory.setItem(footer + 3, PdaIcons.terminal(item(confirming ? Material.RED_CONCRETE : Material.IRON_DOOR,
                text(action, NamedTextColor.RED),
                confirming ? text("もう一度クリックで確定", NamedTextColor.YELLOW)
                        : text(isLeader ? "全員のパーティーがなくなります。" : "パーティーから抜けます。", NamedTextColor.GRAY)),
                confirming ? "leave_confirm" : "leave", true));
    }

    private ItemStack memberHead(Party party, UUID memberId, boolean viewerIsLeader) {
        OfflinePlayer member = Bukkit.getOfflinePlayer(memberId);
        String name = member.getName() != null ? member.getName() : "Unknown";
        boolean leader = party.isLeader(memberId);
        List<Component> lore = new ArrayList<>();
        lore.add(text(leader ? "リーダー" : "メンバー", leader ? NamedTextColor.GOLD : NamedTextColor.GRAY));
        lore.add(text(member.isOnline() ? "オンライン" : "オフライン", member.isOnline() ? NamedTextColor.GREEN : NamedTextColor.DARK_GRAY));
        if (viewerIsLeader && !memberId.equals(player.getUniqueId())) {
            lore.add(Component.empty());
            lore.add(text("左クリック: パーティーから外す", NamedTextColor.RED));
            lore.add(text("右クリック: リーダーを渡す", NamedTextColor.GOLD));
        }
        Component title = leader ? text("★ " + name, NamedTextColor.GOLD) : text(name, NamedTextColor.WHITE);
        return head(member, title, lore.toArray(Component[]::new));
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!event.getInventory().equals(inventory)) return;
        event.setCancelled(true);
        int rawSlot = event.getRawSlot();
        if (rawSlot < 0 || rawSlot >= inventory.getSize() || event.isShiftClick()
                || !(event.isLeftClick() || event.isRightClick())) return;
        Inventory clickedInventory = inventory;
        int clickedRevision = revision;
        ClickType click = event.getClick();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (revision != clickedRevision || !player.getOpenInventory().getTopInventory().equals(clickedInventory)) return;
            handleClick(rawSlot, click);
        });
    }

    private void handleClick(int rawSlot, ClickType click) {
        int footer = inventory.getSize() - 9;
        Party party = manager.getParty(player.getUniqueId());
        if (party != displayedParty || (party != null && party.isLeader(player.getUniqueId()) != displayedLeader)) {
            refresh();
            return;
        }
        int slot = rawSlot >= footer ? footer + (rawSlot % 9 / 3) * 3
                : party == null ? rawSlot / 9 * 9 : rawSlot;
        if (slot == footer + 6) {
            new PDAGUI(player).open();
        } else if (party == null) {
            handleNoPartyClick(slot, footer, click);
        } else {
            handlePartyClick(party, slot, footer, click);
        }
    }

    private void handleNoPartyClick(int slot, int footer, ClickType click) {
        if (slot == CREATE_SLOT) {
            manager.createParty(player);
            refresh();
        } else if (slot == PENDING_INVITE_SLOT) {
            UUID inviterId = manager.getPendingInviter(player.getUniqueId());
            Player inviter = inviterId != null ? Bukkit.getPlayer(inviterId) : null;
            if (inviter == null) return;
            if (click.isRightClick()) manager.declineInvite(player);
            else manager.acceptInvite(player, inviter.getName());
            refresh();
        } else if (slot == footer) {
            openInvite();
        }
    }

    private void handlePartyClick(Party party, int slot, int footer, ClickType click) {
        boolean isLeader = party.isLeader(player.getUniqueId());
        UUID memberId = memberBySlot.get(slot);
        if (memberId != null) {
            if (!isLeader || memberId.equals(player.getUniqueId()) || !party.getMembers().contains(memberId)) return;
            if (click.isRightClick()) manager.transferLeader(player, memberId);
            else manager.kickMember(player, memberId);
            refresh();
        } else if (slot == footer && isLeader) {
            openInvite();
        } else if (slot == footer + 3) {
            long now = System.currentTimeMillis();
            if (now < leaveConfirmUntil) {
                leaveConfirmUntil = 0;
                if (isLeader) manager.disbandParty(party);
                else manager.leaveParty(player);
            } else {
                long confirmation = now + CONFIRM_WINDOW_MS;
                leaveConfirmUntil = confirmation;
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 0.7f);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (leaveConfirmUntil == confirmation && player.getOpenInventory().getTopInventory().equals(inventory)) {
                        leaveConfirmUntil = 0;
                        refresh();
                    }
                }, CONFIRM_WINDOW_MS / 50 + 1);
            }
            refresh();
        }
    }

    private void openInvite() {
        player.closeInventory();
        new PartyInviteGUI(player, 0, manager, plugin).open();
    }

    /** 背景の画像を見せるため空きスロットを残しているので、ドラッグで物を置けないようにする */
    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getInventory().equals(inventory)
                && event.getRawSlots().stream().anyMatch(slot -> slot < inventory.getSize())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getInventory().equals(inventory)) {
            HandlerList.unregisterAll(this);
        }
    }

    // --- アイテム生成 ---

    static Component text(String content, NamedTextColor color) {
        return Component.text(content, color).decoration(TextDecoration.ITALIC, false);
    }

    static ItemStack item(Material material, Component name, Component... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(name);
        if (lore.length > 0) meta.lore(Arrays.asList(lore));
        item.setItemMeta(meta);
        return item;
    }

    static ItemStack head(OfflinePlayer owner, Component name, Component... lore) {
        ItemStack item = item(Material.PLAYER_HEAD, name, lore);
        SkullMeta meta = (SkullMeta) item.getItemMeta();
        meta.setOwningPlayer(owner);
        item.setItemMeta(meta);
        return item;
    }
}

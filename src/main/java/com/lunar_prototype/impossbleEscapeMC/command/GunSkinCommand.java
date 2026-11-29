package com.lunar_prototype.impossbleEscapeMC.command;

import com.lunar_prototype.impossbleEscapeMC.ai.weapon.DatapackGunCatalog;
import com.lunar_prototype.impossbleEscapeMC.api.message.MessageText;
import com.lunar_prototype.impossbleEscapeMC.api.message.Messages;
import com.lunar_prototype.impossbleEscapeMC.core.command.Command;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.DyedItemColor;
import com.lunar_prototype.impossbleEscapeMC.item.datapack.DatapackAmmo;
import com.lunar_prototype.impossbleEscapeMC.modules.core.PlayerData;
import com.lunar_prototype.impossbleEscapeMC.modules.core.PlayerDataModule;
import com.lunar_prototype.impossbleEscapeMC.modules.hideout.HideoutWorldManager;
import com.lunar_prototype.impossbleEscapeMC.modules.raid.RaidModule;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.bukkit.Color;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

@Command(name = "gunskin", description = "手に持った銃のスキンを変更", permission = "iem.gunskin")
public final class GunSkinCommand implements BasicCommand {
    // パック側の gun_skin_shared.STYLES のタイル順。0 は元塗装。
    private static final List<String> SKINS = List.of("default", "crimson_camo", "whiteout", "ion_bloom", "sand", "woodland", "fjord_pixel", "copperhead");
    private static final int COLOR_BASE = 0x49EA00;
    private final Set<String> guns;

    private final PlayerDataModule profiles;
    private final RaidModule raids;
    private final HideoutWorldManager hideouts;

    public GunSkinCommand(List<String> guns, PlayerDataModule profiles, RaidModule raids, HideoutWorldManager hideouts) {
        this.guns = Set.copyOf(guns);
        this.profiles = profiles;
        this.raids = raids;
        this.hideouts = hideouts;
    }

    @Override
    public void execute(@NotNull CommandSourceStack stack, @NotNull String[] args) {
        CommandSender sender = stack.getSender();
        if (args.length > 0 && args[0].equalsIgnoreCase("unlock") && sender.hasPermission("iem.gunskin.admin")) {
            unlock(sender, args);
            return;
        }
        if (!(sender instanceof Player player)) {
            tell(sender, "iem.inventory.gunskin.held");
            return;
        }
        int slot = args.length == 1 ? SKINS.indexOf(args[0].toLowerCase(Locale.ROOT)) : -1;
        if (slot < 0) {
            if (!profiles.isDataAvailable(player.getUniqueId())) {
                tell(player, "iem.inventory.gunskin.unavailable");
                return;
            }
            PlayerData profile = profiles.getPlayerData(player.getUniqueId());
            tell(player, "iem.inventory.gunskin.usage", String.join(" | ", SKINS.stream().filter(profile::hasGunSkin).toList()));
            return;
        }
        repaint(player, slot, false);
    }

    private void repaint(Player player, int slot, boolean confirmed) {
        if (!player.isOnline() || !player.hasPermission("iem.gunskin")) return;
        if (player.isDead() || raids.isInRaid(player) || !(player.getWorld().equals(Bukkit.getWorlds().getFirst())
                || hideouts.isPlayerWorld(player.getWorld()))) {
            tell(player, "iem.inventory.gunskin.location");
            return;
        }
        if (!profiles.isDataAvailable(player.getUniqueId())) {
            tell(player, "iem.inventory.gunskin.unavailable");
            return;
        }
        PlayerData profile = profiles.getPlayerData(player.getUniqueId());
        ItemStack held = player.getInventory().getItemInMainHand();
        String gun = DatapackGunCatalog.gunIdOf(held);
        if (gun == null || !guns.contains(gun)) {
            tell(player, "iem.inventory.gunskin.held");
            return;
        }
        String skin = SKINS.get(slot);
        if (!profile.hasGunSkin(skin)) {
            tell(player, "iem.inventory.gunskin.locked", skin);
            return;
        }
        DyedItemColor current = held.getData(DataComponentTypes.DYED_COLOR);
        int currentSlot = current == null ? 0 : current.color().asRGB() - COLOR_BASE;
        if (current != null && (currentSlot < 1 || currentSlot >= SKINS.size())) {
            tell(player, "iem.inventory.gunskin.conflict");
            return;
        }
        if (!confirmed && !profile.hasGunSkin(SKINS.get(currentSlot))) {
            // 弾数やアニメーションの更新をまたいでも、確認した同じ銃・同じ塗装だけを対象にする。
            if (DatapackAmmo.instanceId(held) == null) {
                held = DatapackAmmo.withInstanceId(held);
                player.getInventory().setItemInMainHand(held);
            }
            String instanceId = DatapackAmmo.instanceId(held);
            int hand = player.getInventory().getHeldItemSlot();
            var button = MessageText.of("iem.inventory.gunskin.confirm_button").color(NamedTextColor.YELLOW)
                    .clickEvent(ClickEvent.callback(audience -> {
                        if (!(audience instanceof Player p) || !p.getUniqueId().equals(player.getUniqueId())) return;
                        ItemStack live = p.getInventory().getItemInMainHand();
                        DyedItemColor liveColor = live.getData(DataComponentTypes.DYED_COLOR);
                        if (hand != p.getInventory().getHeldItemSlot() || !gun.equals(DatapackGunCatalog.gunIdOf(live))
                                || !instanceId.equals(DatapackAmmo.instanceId(live))
                                || liveColor == null || current.color().asRGB() != liveColor.color().asRGB()) {
                            tell(p, "iem.inventory.gunskin.changed");
                            return;
                        }
                        repaint(p, slot, true);
                    }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofSeconds(30)).build()));
            tell(player, "iem.inventory.gunskin.confirm", SKINS.get(currentSlot), skin, button);
            return;
        }
        if (slot != currentSlot) {
            ItemStack changed = held.clone();
            if (slot == 0) changed.resetData(DataComponentTypes.DYED_COLOR);
            else changed.setData(DataComponentTypes.DYED_COLOR, DyedItemColor.dyedItemColor(Color.fromRGB(COLOR_BASE + slot)));
            player.getInventory().setItemInMainHand(changed);
        }
        tell(player, "iem.inventory.gunskin.applied", gun, skin);
    }

    private void unlock(CommandSender sender, String[] args) {
        int slot = args.length == 3 ? SKINS.indexOf(args[2].toLowerCase(Locale.ROOT)) : -1;
        if (slot < 1) {
            tell(sender, "iem.inventory.gunskin.unlock_usage");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null || !profiles.isDataAvailable(target.getUniqueId())) {
            tell(sender, "iem.inventory.gunskin.unavailable");
            return;
        }
        String skin = SKINS.get(slot);
        if (profiles.getPlayerData(target.getUniqueId()).unlockGunSkin(skin)) {
            profiles.saveAsync(target.getUniqueId());
            if (!target.equals(sender)) tell(target, "iem.inventory.gunskin.unlocked", skin);
        }
        tell(sender, "iem.inventory.gunskin.granted", target.getName(), skin);
    }

    private static void tell(CommandSender recipient, String key, Object... args) {
        Messages.chat(recipient, key, MessageText.of(key, args));
    }

    @Override
    public @NotNull List<String> suggest(@NotNull CommandSourceStack stack, @NotNull String[] args) {
        CommandSender sender = stack.getSender();
        boolean admin = sender.hasPermission("iem.gunskin.admin");
        List<String> choices = new ArrayList<>();
        if (args.length == 1) {
            if (sender instanceof Player p && profiles.isDataAvailable(p.getUniqueId())) {
                choices.addAll(SKINS.stream().filter(profiles.getPlayerData(p.getUniqueId())::hasGunSkin).toList());
            }
            if (admin) choices.add("unlock");
        } else if (admin && args.length == 2 && args[0].equalsIgnoreCase("unlock")) {
            Bukkit.getOnlinePlayers().forEach(p -> choices.add(p.getName()));
        } else if (admin && args.length == 3 && args[0].equalsIgnoreCase("unlock")) {
            choices.addAll(SKINS.subList(1, SKINS.size()));
        } else return List.of();
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return choices.stream().filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }
}

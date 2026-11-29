package com.lunar_prototype.impossbleEscapeMC.modules.battlepass;

import com.lunar_prototype.impossbleEscapeMC.core.di.annotations.Inject;
import com.lunar_prototype.impossbleEscapeMC.core.di.annotations.Service;
import com.lunar_prototype.impossbleEscapeMC.core.lifecycle.Startable;
import com.lunar_prototype.impossbleEscapeMC.core.lifecycle.Stoppable;
import com.lunar_prototype.impossbleEscapeMC.effect.ScreenEffectService;
import com.lunar_prototype.impossbleEscapeMC.item.registry.ItemRegistry;
import com.lunar_prototype.impossbleEscapeMC.loot.event.LootItemRevealEvent;
import com.lunar_prototype.impossbleEscapeMC.modules.core.PlayerData;
import com.lunar_prototype.impossbleEscapeMC.modules.core.PlayerDataModule;
import com.lunar_prototype.impossbleEscapeMC.modules.hideout.HideoutWorldManager;
import com.lunar_prototype.impossbleEscapeMC.modules.raid.RaidModule;
import com.lunar_prototype.impossbleEscapeMC.modules.raid.RaidInstance;
import com.lunar_prototype.impossbleEscapeMC.modules.raid.result.RaidReport;
import com.lunar_prototype.impossbleEscapeMC.util.PDCKeys;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.java.JavaPlugin;

@Service
public final class BattlePass implements Startable, Stoppable, Listener {
    enum Metric { SEARCH, EXTRACT, SCAV, MED, FOOD, ELECTRONICS, FACTORY, COAST }
    record Task(String key, String label, Metric metric, int goal, int xp, int week) {}
    record Skin(String id, String label, String rarity, int color) {}
    record Opened(Skin skin, boolean duplicate) {}

    static final int[] REWARDS = {5000,0,5000,7500,0,10000,5000,15000,0,5000,
            5000,7500,5000,0,7500,5000,7500,5000,15000,-1};
    static final List<Skin> SKINS = List.of(
            new Skin("sand","SAND","COMMON",0xa9ae99), new Skin("woodland","WOODLAND","COMMON",0xa9ae99),
            new Skin("crimson_camo","CRIMSON CAMO","RARE",0x5ea8d6), new Skin("whiteout","WHITEOUT","RARE",0x5ea8d6),
            new Skin("fjord_pixel","FJORD PIXEL","RARE",0x5ea8d6), new Skin("copperhead","COPPERHEAD","EPIC",0xb48ce6),
            new Skin("ion_bloom","ION BLOOM","LEGENDARY",0xedb55f));
    private static final List<Task> TASKS = List.of(
            new Task("d:search","別々のコンテナを4個調べる",Metric.SEARCH,4,250,0),
            new Task("d:extract","レイドから1回脱出する",Metric.EXTRACT,1,400,0),
            new Task("w1:extract","レイドから計3回脱出する",Metric.EXTRACT,3,1200,1),
            new Task("w1:reach","薬品工場の休憩所と研究室を偵察する",Metric.FACTORY,2,1200,1),
            new Task("w1:med","レイドで見つけた医療品を4個持ち帰る",Metric.MED,4,1300,1),
            new Task("w2:food","レイドで見つけた食料を4個持ち帰る",Metric.FOOD,4,1300,2),
            new Task("w2:search","別々のコンテナを12個調べる",Metric.SEARCH,12,1200,2),
            new Task("w2:extract","レイドから計3回脱出する",Metric.EXTRACT,3,1200,2),
            new Task("w3:reach","沿岸工業地区の物流倉庫1・2を偵察する",Metric.COAST,2,1200,3),
            new Task("w3:scav","SCAVを15人倒す",Metric.SCAV,15,1200,3),
            new Task("w3:electronics","レイドで見つけた電子部品を4個持ち帰る",Metric.ELECTRONICS,4,1300,3),
            new Task("w4:extract","レイドから計3回脱出する",Metric.EXTRACT,3,1200,4),
            new Task("w4:search","別々のコンテナを12個調べる",Metric.SEARCH,12,1200,4),
            new Task("w4:med","レイドで見つけた医療品を4個持ち帰る",Metric.MED,4,1300,4));
    private static final ZoneId ZONE = ZoneId.of("Asia/Tokyo");
    private static final Set<String> ELECTRONICS = Set.of("ram","copper_wire","usb","graphics_card","mini_battery");
    private final JavaPlugin plugin;
    private final PlayerDataModule players;
    private final Supplier<RaidModule> raids;
    private LocalDate start;

    @Inject
    public BattlePass(JavaPlugin plugin, PlayerDataModule players, Supplier<RaidModule> raids) {
        this.plugin = plugin;
        this.players = players;
        this.raids = raids;
    }

    @Override public void start() {
        if (!plugin.getConfig().getBoolean("battle-pass.enabled", true)) return;
        String date = plugin.getConfig().getString("battle-pass.season-start", "");
        if (date == null || date.isBlank()) {
            start = LocalDate.now(ZONE);
            plugin.getConfig().set("battle-pass.season-start", start.toString());
            plugin.saveConfig();
        } else try {
            start = LocalDate.parse(date);
        } catch (java.time.format.DateTimeParseException e) {
            plugin.getLogger().warning("Invalid battle-pass.season-start. Use YYYY-MM-DD.");
            return;
        }
    }

    @Override public void stop() {
        start = null;
    }

    public boolean available() { return start != null && !LocalDate.now(ZONE).isBefore(start); }
    boolean active() { return available() && LocalDate.now(ZONE).isBefore(start.plusDays(28)); }
    int week() { return !available() ? 0 : Math.min(4, 1+(int) ChronoUnit.DAYS.between(start,LocalDate.now(ZONE))/7); }
    List<Task> tasks() { return TASKS.stream().filter(t -> t.week()<=week()).toList(); }

    public boolean canOpen(Player player) {
        return available() && player.isOnline() && !player.isDead() && !ScreenEffectService.isDeathSceneActive(player)
                && !raids.get().isInRaid(player)
                && (player.getWorld().equals(Bukkit.getWorlds().getFirst()) || player.getWorld().getName().equals(HideoutWorldManager.PLAYER_WORLD_NAME))
                && players.isDataAvailable(player.getUniqueId());
    }

    PlayerData playerData(Player player) { return players.getPlayerData(player.getUniqueId()); }

    PassProgress progress(PlayerData data) {
        PassProgress progress = data.battlePass(start.toString());
        LocalDate lastDay = start.plusDays(27);
        LocalDate today = LocalDate.now(ZONE);
        progress.rollover((today.isAfter(lastDay) ? lastDay : today).toString());
        return progress;
    }

    static int threshold(int tier) { return tier <= 1 ? 0 : 600+(tier-2)*1000; }
    static int tier(int xp) {
        if (xp < 600) return 1;
        return Math.min(20,2+(xp-600)/1000);
    }

    static boolean ready(PassProgress p, Task t) {
        return !p.claimedTasks.contains(t.key()) && p.tasks.getOrDefault(t.key(),0)>=t.goal();
    }
    static boolean tierReady(PassProgress p, int tier) {
        return tier>=1 && tier<=tier(p.xp) && !p.claimedTiers.contains(tier);
    }

    public boolean hasPendingRewards(Player player) {
        PassProgress p=progress(playerData(player));
        return p.crates+p.guaranteedCrates>0 || tier(p.xp)>p.claimedTiers.size();
    }

    public String summary(Player player) {
        if (!available() || !players.isDataAvailable(player.getUniqueId())) return "";
        PassProgress p = progress(playerData(player));
        int count = tier(p.xp)-p.claimedTiers.size();
        return "受取 "+count+"  /  クレート "+(p.crates+p.guaranteedCrates);
    }

    public int readyTasks(Player player) {
        if (!available() || !players.isDataAvailable(player.getUniqueId())) return 0;
        PassProgress p = progress(playerData(player));
        return (int)tasks().stream().filter(t->ready(p,t)).count();
    }

    boolean claimTier(Player player,int tier) {
        if (!canOpen(player)) return false;
        PlayerData data = playerData(player);
        PassProgress p = progress(data);
        if (!tierReady(p,tier)) return false;
        int reward=REWARDS[tier-1];
        if (reward > 0) data.setBalance(data.getBalance()+reward);
        else if(reward==0) p.crates++;
        else p.guaranteedCrates++;
        p.claimedTiers.add(tier);
        save(player,data);
        return true;
    }

    void claimTasks(Player player,String key,String day) {
        if (!canOpen(player)) return;
        PlayerData data=playerData(player);
        PassProgress p=progress(data);
        if (!p.day.equals(day)) return;
        int gained=0;
        for(Task t:tasks()) {
            if((key==null||key.equals(t.key())) && ready(p,t)) {
                p.claimedTasks.add(t.key());
                gained+=t.xp();
            }
        }
        if(gained>0){p.xp+=gained;save(player,data);}
    }

    Opened open(Player player,boolean guaranteed) {
        if(!canOpen(player)) return null;
        PlayerData data=playerData(player);
        PassProgress p=progress(data);
        if(guaranteed ? p.guaranteedCrates==0 : p.crates==0) return null;
        List<Skin> pool = guaranteed ? SKINS.stream().filter(s->!data.hasGunSkin(s.id())).toList() : SKINS;
        if(pool.isEmpty()) return null;
        Skin result=pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        if(guaranteed) p.guaranteedCrates--; else p.crates--;
        boolean duplicate=!data.unlockGunSkin(result.id());
        if(duplicate) data.setBalance(data.getBalance()+5000);
        save(player,data);
        return new Opened(result,duplicate);
    }

    private void save(Player player,PlayerData data) {
        data.setDirty(true);
        players.saveAsync(player.getUniqueId());
    }

    private boolean advance(PassProgress p,Metric metric,int count,String source) {
        boolean changed=false;
        for(Task task:tasks()){
            if(task.metric()!=metric) continue;
            int before=p.tasks.getOrDefault(task.key(),0);
            if(count<=0 || before>=task.goal()) continue;
            if(source!=null && !p.sources.computeIfAbsent(task.key(),k->new HashSet<>()).add(source)) continue;
            p.tasks.put(task.key(),Math.min(task.goal(),before+count));
            changed=true;
        }
        return changed;
    }

    private void record(Player player,Metric metric,String source,String session) {
        if (!players.isDataAvailable(player.getUniqueId())) return;
        PlayerData data=playerData(player);
        PassProgress p=progress(data);
        if(advance(p,metric,1,source)){
            p.advancedRaids.add(session);
            save(player,data);
        }
    }

    @EventHandler public void searched(LootItemRevealEvent event) {
        if(!active() || !event.isSearchCompletion() || event.containerId()==null) return;
        RaidInstance raid=raids.get().getRaidOf(event.getPlayer());
        if(raid!=null && raid.getWorldName().equals(event.getPlayer().getWorld().getName()))
            record(event.getPlayer(),Metric.SEARCH,raid.battlePassSessionId()+":"+event.containerId(),raid.battlePassSessionId());
    }

    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void moved(PlayerMoveEvent event) {
        if(!active() || week()<1 || !event.hasChangedBlock()) return;
        Player player=event.getPlayer();
        RaidInstance raid=raids.get().getRaidOf(player);
        Location at=event.getTo();
        if(raid==null || !raid.getWorldName().equals(at.getWorld().getName())) return;
        if(raid.getMapId().equals("factory")){
            if(near(at,178,-33,119)) record(player,Metric.FACTORY,"break",raid.battlePassSessionId());
            if(near(at,195,-34,107)) record(player,Metric.FACTORY,"lab",raid.battlePassSessionId());
        } else if(week()>=3 && raid.getMapId().equals("costal")){
            if(near(at,-192,1,84)) record(player,Metric.COAST,"warehouse1",raid.battlePassSessionId());
            if(near(at,-256,1,84)) record(player,Metric.COAST,"warehouse2",raid.battlePassSessionId());
        }
    }

    private static boolean near(Location at,int x,int y,int z) {
        double dx=at.getX()-x,dy=at.getY()-y,dz=at.getZ()-z;
        return dx*dx+dy*dy+dz*dz<=100 && Math.abs(dy)<=2;
    }

    public int complete(Player player,String session,RaidReport report) {
        if(!active() || !players.isDataAvailable(player.getUniqueId())) return 0;
        PlayerData data=playerData(player);
        PassProgress p=progress(data);
        if(!p.recordedRaids.add(session)) return 0;
        boolean changed=p.advancedRaids.remove(session);
        changed |= advance(p,Metric.SCAV,(int)report.kills().stream().filter(k->k.kind()==RaidReport.Kind.SCAV).count(),null);
        if(report.survived()){
            changed |= advance(p,Metric.EXTRACT,1,null);
            for(var loot:report.loot()){
                var meta=loot.item().getItemMeta();
                if(meta==null || meta.getPersistentDataContainer().getOrDefault(PDCKeys.RAID_BROUGHT_IN,PDCKeys.BOOLEAN,(byte)0)==1) continue;
                String id=meta.getPersistentDataContainer().get(PDCKeys.ITEM_ID,PDCKeys.STRING);
                if(id==null) continue;
                var item=ItemRegistry.get(id);
                int n=loot.item().getAmount();
                if(item!=null && item.medStats!=null) changed |= advance(p,Metric.MED,n,null);
                if(item!=null && "FOOD".equals(item.type)) changed |= advance(p,Metric.FOOD,n,null);
                if(ELECTRONICS.contains(id)) changed |= advance(p,Metric.ELECTRONICS,n,null);
            }
        }
        save(player,data);
        return changed?readyTasks(player):0;
    }
}

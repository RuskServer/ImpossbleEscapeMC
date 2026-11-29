package com.lunar_prototype.impossbleEscapeMC.modules.battlepass;

import com.lunar_prototype.impossbleEscapeMC.core.di.annotations.Inject;
import com.lunar_prototype.impossbleEscapeMC.core.di.annotations.Service;
import com.lunar_prototype.impossbleEscapeMC.core.lifecycle.Stoppable;
import com.lunar_prototype.impossbleEscapeMC.gui.DialogLine;
import com.lunar_prototype.impossbleEscapeMC.gui.TerminalFont;
import com.lunar_prototype.impossbleEscapeMC.modules.core.PlayerData;
import com.lunar_prototype.impossbleEscapeMC.util.FontWidths;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import static com.lunar_prototype.impossbleEscapeMC.gui.TerminalPalette.*;

@Service
public final class BattlePassDialog implements Listener, Stoppable {
    private static final Key FONT=Key.key("iem","battle_pass");
    private static final int WIDTH=332;
    private static final Key SHIFT_3=Key.key("iem","shift_3");
    enum Tab { REWARDS, TASKS, CRATES }
    record Footer(String label,Runnable action) {}
    private final JavaPlugin plugin;
    private final BattlePass pass;
    private final Map<UUID,Session> sessions=new HashMap<>();

    static final class Session {
        final Runnable back;
        Tab tab;
        int left;
        int selected;
        int week=-1;
        int taskOffset;
        int skin;
        int revision;
        int openingTick;
        boolean guaranteed;
        BattlePass.Opened opened;
        BukkitTask animation;

        Session(Tab tab,int tier,Runnable back) {
            this.tab=tab;
            this.selected=tier;
            this.left=Math.clamp(tier-2,1,16);
            this.back=back;
        }
        void stop() {
            if(animation!=null) animation.cancel();
            animation=null;
        }
    }

    @Inject
    public BattlePassDialog(JavaPlugin plugin,BattlePass pass) {
        this.plugin=plugin;
        this.pass=pass;
    }

    @Override public void stop() {
        sessions.values().forEach(Session::stop);
        sessions.clear();
    }
    @EventHandler public void quit(PlayerQuitEvent event) {
        Session session=sessions.remove(event.getPlayer().getUniqueId());
        if(session!=null) session.stop();
    }

    public boolean hasReadyTasks(Player player) { return pass.canOpen(player)&&pass.readyTasks(player)>0; }
    public void openRewards(Player player,Runnable back) { open(player,Tab.REWARDS,back); }
    public void openTasks(Player player,Runnable back) { open(player,Tab.TASKS,back); }

    private void open(Player player,Tab tab,Runnable back) {
        if(!pass.canOpen(player)) return;
        PassProgress progress=pass.progress(pass.playerData(player));
        Session s=new Session(tab,BattlePass.tier(progress.xp),back);
        if(tab==Tab.TASKS) {
            s.week=pass.tasks().stream().filter(task->BattlePass.ready(progress,task))
                    .mapToInt(BattlePass.Task::week).findFirst().orElse(0);
        }
        Session old=sessions.put(player.getUniqueId(),s);
        if(old!=null) old.stop();
        show(player,s);
    }

    private void close(Player player,Session s) {
        if(!sessions.remove(player.getUniqueId(),s)) return;
        s.stop();
        player.closeDialog();
        if(pass.canOpen(player)) s.back.run();
    }

    private ClickEvent click(Player player,Session s,Runnable action) {
        int revision=s.revision;
        if(player==null) return null;
        return ClickEvent.callback(audience->{
            if(!(audience instanceof Player clicked)||!clicked.getUniqueId().equals(player.getUniqueId())) return;
            onMainThread(()->{
                if(sessions.get(player.getUniqueId())==s&&s.revision==revision&&pass.canOpen(player)) action.run();
            });
        },ClickCallback.Options.builder().uses(ClickCallback.UNLIMITED_USES).lifetime(Duration.ofMinutes(10)).build());
    }

    private void onMainThread(Runnable action) {
        if(Bukkit.isPrimaryThread()) action.run();
        else Bukkit.getScheduler().runTask(plugin,action);
    }

    private ActionButton button(Player player,Session s,String label,int width,Runnable action) {
        return ActionButton.create(Component.text(label),null,width,
                action==null?null:DialogAction.staticAction(click(player,s,action)));
    }

    private void tab(Player player,Session s,Tab tab) {
        s.tab=tab;
        show(player,s);
    }

    private void show(Player player,Session s) {
        PlayerData data=pass.playerData(player);
        PassProgress p=pass.progress(data);
        s.revision++;
        if(s.opened!=null) {
            opening(player,s);
            return;
        }
        List<DialogLine> body=new ArrayList<>();
        Footer footer=layout(player,s,p,data,body);
        dialog(player,"PDA − バトルパス",List.of(paper(body)),
                List.of(button(player,s,footer.label(),148,footer.action())),button(player,s,"閉じる",148,()->close(player,s)),true);
    }

    Footer layout(Player player,Session s,PassProgress p,PlayerData data,List<DialogLine> body) {
        body.addAll(header(player,s,p));
        return switch(s.tab) {
            case REWARDS -> rewards(player,s,p,body);
            case TASKS -> tasks(player,s,p,body);
            case CRATES -> crates(player,s,p,data,body);
        };
    }

    private List<DialogLine> header(Player player,Session s,PassProgress p) {
        List<DialogLine> rows=rows(6);
        DialogLine first=rows.getFirst();
        // 共通のトレーダー端末を同じ密度で使用する。
        for(int i=0;i<3;i++) first.stamp(TerminalFont.TRADER_FONT,(char)(TerminalFont.CONTROL_HEADER_BASE+i),108,4+i*108);
        int level=BattlePass.tier(p.xp);
        int gained=p.xp-BattlePass.threshold(level);
        int need=BattlePass.threshold(level+1)-BattlePass.threshold(level);
        first.moveTo(13).text("SEASON  /  第"+pass.week()+"週",INK)
                .moveTo(151).text("TIER "+two(level),AMBER)
                .moveTo(206).text(level==20?"MAX":"XP "+gained+"/"+need,INK)
                .textRight("箱 "+(p.crates+p.guaranteedCrates),OK,313);
        DialogLine bar=rows.get(2);
        int step=level==20?20:Math.clamp(gained*20/need,0,20);
        bar.moveTo(13).text("T"+two(level),AMBER).moveTo(34)
                .glyph(FONT,(char)(0xe360+step),192,null,null)
                .textRight(!pass.active()?"シーズン終了":level==20?"全ティア到達":"次まで "+(need-gained)+" XP",AMBER,314);
        DialogLine tabs=rows.get(4).moveTo(12);
        int pending=level-p.claimedTiers.size(), ready=readyTasks(p);
        String[] labels={"報酬 "+pending,"タスク "+ready,"クレート "+(p.crates+p.guaranteedCrates)};
        for(Tab t:Tab.values()) {
            boolean selected=s.tab==t;
            String label=labels[t.ordinal()];
            int width=TerminalFont.boxArtWidth(label);
            tabs.box(TerminalFont.TRADER_FONT,TerminalFont.boxGlyph(label,selected?TerminalFont.BOX_TAB_ON:TerminalFont.BOX_TAB),
                    width,label,selected?DARK:AMBER,selected,click(player,s,()->tab(player,s,t)),null).shift(4);
        }
        return rows;
    }

    private Footer rewards(Player player,Session s,PassProgress p,List<DialogLine> body) {
        List<DialogLine> rows=rows(11);
        panel(rows.getFirst(),0xe300);
        DialogLine title=rows.getFirst();
        title.moveTo(13).text(SHIFT_3,"SUPPLY TRACK",INK,null,null)
                .moveTo(90).text(SHIFT_3,two(s.left)+"-"+two(s.left+4)+"/20",AMBER_DIM,null,null);
        for(int tier=1;tier<=20;tier++){
            int x=162+(tier-1)*8, target=tier;
            boolean done=p.claimedTiers.contains(tier);
            Component hint=Component.text("TIER "+two(tier)+"  "+rewardName(BattlePass.REWARDS[tier-1]));
            ClickEvent jump=click(player,s,()->{
                s.selected=target;
                s.left=Math.clamp(target-2,1,16);
                show(player,s);
            });
            title.moveTo(x).glyph(FONT,'\ue375',6,done?OK:tier<=BattlePass.tier(p.xp)?AMBER:TextColor.color(0x343629),jump,hint);
            if(BattlePass.REWARDS[tier-1]<=0) title.stamp(FONT,'\ue376',2,x+2,AMBER_DIM);
        }
        rows.get(1).stamp(FONT,'\ue377',38,162+(s.left-1)*8,AMBER);
        int tier=s.selected, reward=BattlePass.REWARDS[tier-1];
        boolean ready=BattlePass.tierReady(p,tier),done=p.claimedTiers.contains(tier);
        Runnable claim=ready?()->{pass.claimTier(player,tier);show(player,s);}:null;
        boolean prev=s.left>1,next=s.left<16;
        rows.get(4).moveTo(9).glyph(FONT,prev?'\ue350':'\ue351',14,
                prev?click(player,s,()->page(player,s,-1)):null,Component.text("前の5ティア"))
                .moveTo(309).glyph(FONT,next?'\ue352':'\ue353',14,
                        next?click(player,s,()->page(player,s,1)):null,Component.text("次の5ティア"));
        for(int i=0;i<5;i++) tierCard(rows,player,s,p,s.left+i,29+55*i);
        body.addAll(rows);

        List<DialogLine> detail=row(ready,!ready&&!done);
        detail.get(0).stamp(TerminalFont.TRADER_FONT,TerminalFont.RING,22,4);
        detail.get(0).stamp(FONT,smallReward(reward),16,7);
        detail.get(0).moveTo(34).text("TIER "+two(tier),AMBER)
                .moveTo(81).text(rewardName(reward),ready||done?INK:DIM);
        detail.get(1).moveTo(34).text(reward>0?"所持金へ加算":reward==0?"全7柄から抽選・重複時は5,000 ₽":"未解放の武器スキン1種を確定で解放",NOTE);
        if(ready) actionChip(detail.get(1),272,"受取",click(player,s,claim));
        else if(done&&reward<=0&&(reward==0?p.crates>0:p.guaranteedCrates>0))
            actionChip(detail.get(1),272,"開封",click(player,s,()->tab(player,s,Tab.CRATES)));
        else detail.getFirst().textRight(done?"受領済":"残 "+moneyXp(BattlePass.threshold(tier)-p.xp),done?OK:NOTE,320);
        body.addAll(detail);
        return new Footer(ready?"受け取る":done?"受領済":"未到達",claim);
    }

    private void tierCard(List<DialogLine> rows,Player player,Session s,PassProgress p,int tier,int x) {
        boolean done=p.claimedTiers.contains(tier),ready=BattlePass.tierReady(p,tier);
        int reward=BattlePass.REWARDS[tier-1];
        TextColor color=done?OK:ready?AMBER:DIM;
        ClickEvent select=click(player,s,()->{s.selected=tier;show(player,s);});
        Component hint=Component.text("TIER "+two(tier)+"  "+rewardName(reward));
        rows.get(2).moveTo(x).glyph(FONT,(char)(done?0xe310:ready?0xe311:reward<0?0xe354:0xe312),52,select,hint);
        if(s.selected==tier) rows.get(2).stamp(FONT,'\ue313',56,x-2);
        DialogLine num=rows.get(3).moveTo(x+4).text(two(tier),color,select,hint);
        if(done) num.stamp(TerminalFont.QUEST_FONT,TerminalFont.CHECK_ON,8,x+40,OK);
        else if(ready) num.stamp(FONT,'\ue378',3,x+43,AMBER);
        else num.stamp(TerminalFont.TRADER_FONT,TerminalFont.LOCK,7,x+41);
        rows.get(4).moveTo(x+8).glyph(FONT,rewardGlyph(reward),36,
                ready||done?NamedTextColor.WHITE:DIM,select,hint);
        String shortName=reward>0?money(reward):reward==0?"クレート":"確定箱";
        rows.get(7).moveTo(x+(52-FontWidths.width(shortName))/2).text(shortName,color,select,hint);
        String status=done?"受領済":ready?"受領可":"未到達";
        rows.get(8).moveTo(x+(52-FontWidths.width(status))/2).text(status,color,select,hint);
    }

    private void page(Player player,Session s,int direction) {
        s.left=Math.clamp(s.left+direction*5,1,16);
        s.selected=s.left;
        show(player,s);
    }

    private int readyTasks(PassProgress p) {
        return (int)pass.tasks().stream().filter(task->BattlePass.ready(p,task)).count();
    }

    private Footer tasks(Player player,Session s,PassProgress p,List<DialogLine> body) {
        DialogLine filters=line().moveTo(4);
        for(int i=-1;i<=pass.week();i++) {
            int week=i;
            String label=week<0?"すべて":week==0?"デイリー":"第"+week+"週";
            boolean active=week==s.week;
            filters.box(label,active?TerminalFont.BOX_TAB_ON:TerminalFont.BOX_TAB,active?DARK:AMBER,
                    click(player,s,()->{s.week=week;s.taskOffset=0;show(player,s);}),null).shift(3);
        }
        body.add(filters);
        List<BattlePass.Task> tasks=pass.tasks().stream().filter(t->s.week<0||t.week()==s.week).toList();
        int maxOffset=Math.max(0,tasks.size()-4);
        s.taskOffset=Math.clamp(s.taskOffset,0,maxOffset);
        DialogLine pager=line();
        if(maxOffset>0) {
            pager.moveTo(169).text(SHIFT_3,(s.taskOffset+1)+"-"+Math.min(s.taskOffset+4,tasks.size())+" / "+tasks.size(),NOTE,null,null);
            if(s.taskOffset>0) pager.moveTo(244).text(SHIFT_3,"< 前へ",AMBER,click(player,s,()->{s.taskOffset-=4;show(player,s);}),null);
            if(s.taskOffset<maxOffset) pager.moveTo(286).text(SHIFT_3,"次へ >",AMBER,click(player,s,()->{s.taskOffset+=4;show(player,s);}),null);
        }
        body.add(pager);
        body.add(line());
        for(var task:tasks.subList(s.taskOffset,Math.min(s.taskOffset+4,tasks.size()))) {
            boolean ready=BattlePass.ready(p,task),done=p.claimedTasks.contains(task.key());
            List<DialogLine> row=row(ready,done);
            int count=p.tasks.getOrDefault(task.key(),0);
            row.getFirst().stamp(TerminalFont.TRADER_FONT,TerminalFont.RING,22,4)
                    .stamp(FONT,taskIcon(task.metric()),16,7);
            row.getFirst().moveTo(34).text(FontWidths.truncate(task.label(),196),done?DIM:INK)
                    .textRight("+"+task.xp()+" XP",AMBER,264);
            if(s.week<0) row.get(1).textRight(task.week()==0?"DAILY":"W"+task.week(),NOTE,263);
            row.get(1).stamp(FONT,(char)(0xe390+Math.clamp(count*20/task.goal(),0,20)),56,34,ready||done?OK:AMBER)
                    .moveTo(97).text(count+" / "+task.goal(),ready?OK:NOTE);
            if(ready) {
                String day=p.day;
                actionChip(row.get(1),272,"受取",click(player,s,()->{
                    pass.claimTasks(player,task.key(),day);show(player,s);
                }));
            } else row.get(1).textRight(done?"受領済":"進行中",done?OK:NOTE,311);
            body.addAll(row);
        }
        String day=p.day;
        int ready=readyTasks(p);
        return new Footer(ready>0?"まとめて受取 ("+ready+"件)":"受取可能なタスクなし",ready>0
                ?()->{pass.claimTasks(player,null,day);show(player,s);}:null);
    }

    private Footer crates(Player player,Session s,PassProgress p,PlayerData data,List<DialogLine> body) {
        boolean unowned=BattlePass.SKINS.stream().anyMatch(skin->!data.hasGunSkin(skin.id()));
        for(int i=0;i<2;i++){
            boolean guaranteed=i==1;
            int count=guaranteed?p.guaranteedCrates:p.crates;
            boolean canOpen=count>0&&(!guaranteed||unowned);
            List<DialogLine> row=row(canOpen,false);
            row.getFirst().stamp(TerminalFont.TRADER_FONT,TerminalFont.RING,22,4)
                    .stamp(FONT,smallReward(guaranteed?-1:0),16,7);
            row.get(0).moveTo(34).text(rewardName(guaranteed?-1:0),INK).textRight("所持 "+count+"個",AMBER,263);
            String hint=guaranteed?"未解放の柄を1種確定で解放":"全7柄から抽選・重複時は5,000 ₽";
            if(guaranteed&&count>0&&!unowned) hint="全柄解放済み・クレートは保管";
            row.get(1).moveTo(34).text(hint,NOTE);
            if(canOpen) actionChip(row.get(1),272,"開封",click(player,s,()->openCrate(player,s,guaranteed)));
            body.addAll(row);
        }
        List<DialogLine> armory=rows(9);
        panel(armory.getFirst(),0xe3b0);
        armory.get(1).moveTo(14).text("収録スキン",AMBER_DIM);
        String[] shortNames={"SAND","WOODLAND","CRIMSON","WHITEOUT","FJORD","COPPER","ION BLOOM"};
        for(int i=0;i<BattlePass.SKINS.size();i++){
            int index=i;
            var skin=BattlePass.SKINS.get(i);
            int x=14+(i/4)*74,y=2+i%4;
            boolean owned=data.hasGunSkin(skin.id());
            ClickEvent select=click(player,s,()->{s.skin=index;show(player,s);});
            armory.get(y).moveTo(x).glyph(FONT,'\ue378',3,TextColor.color(skin.color()),select,null);
            armory.get(y).moveTo(x+5).text(shortNames[i],s.skin==i?AMBER:owned?OK:NOTE,
                    select,Component.text(skin.label()+" / "+skin.rarity()));
        }
        var selected=BattlePass.SKINS.get(s.skin);
        boolean owned=data.hasGunSkin(selected.id());
        armory.get(1).moveTo(176).text(selected.label(),INK);
        armory.get(2).stamp(FONT,(char)(0xe3e0+s.skin),96,197);
        armory.get(6).moveTo(176).text(selected.rarity(),TextColor.color(selected.color()));
        armory.get(7).moveTo(176).text(owned?"解放済み・対応銃5種":"未解放・クレートから入手",owned?OK:NOTE);
        body.addAll(armory);
        boolean guaranteed=p.crates==0&&p.guaranteedCrates>0&&unowned;
        Runnable open=p.crates>0||guaranteed?()->openCrate(player,s,guaranteed):null;
        return new Footer(guaranteed?"確定クレートを開封":open!=null?"スキンクレートを開封":"開封できるクレートなし",open);
    }

    private void openCrate(Player player,Session s,boolean guaranteed) {
        s.opened=pass.open(player,guaranteed);
        if(s.opened==null){show(player,s);return;}
        s.guaranteed=guaranteed;
        s.skin=BattlePass.SKINS.indexOf(s.opened.skin());
        s.openingTick=0;
        player.playSound(player,"minecraft:block.iron_door.open",.55f,.8f);
        show(player,s);
        s.animation=Bukkit.getScheduler().runTaskTimer(plugin,()->{
            if(sessions.get(player.getUniqueId())!=s||!pass.canOpen(player)) {s.stop();return;}
            if(s.openingTick+3>=66){
                finish(player,s);
                return;
            }
            int previous=s.openingTick;
            s.openingTick+=3;
            if(s.openingTick>=12){
                show(player,s);
                if(previous<12 || Math.round(reelPosition(previous))!=Math.round(reelPosition(s.openingTick))) {
                    player.playSound(player,"minecraft:block.note_block.hat",.3f,1.1f);
                }
            }
        },3L,3L);
    }

    private void finish(Player player,Session s) {
        if(s.openingTick>=66) return;
        s.stop();
        s.openingTick=66;
        player.playSound(player,"minecraft:block.note_block.chime",.7f,1.0f);
        show(player,s);
    }

    private static double reelPosition(int tick) {
        double remaining=Math.clamp((66-tick)/54.0,0.0,1.0);
        return 16-16*remaining*remaining*remaining;
    }

    List<DialogLine> openingLines(Session s) {
        List<DialogLine> rows=rows(21);
        panel(rows.getFirst(),0xe3c0);
        rows.get(1).moveTo(13).text("スキン照合",INK);
        boolean reveal=s.openingTick>=66;
        rows.get(1).textRight(reveal?s.opened.duplicate()?"重複補償":"新規スキン解放":s.openingTick<12?"封印解除中":"照合中",reveal?OK:AMBER,314);
        if(s.openingTick<12){
            rows.get(6).stamp(FONT,s.guaranteed?'\ue324':'\ue323',72,130);
            center(rows.get(13),"封印を解除中",AMBER);
        } else if(!reveal){
            double point=reelPosition(s.openingTick);
            int center=(int)Math.round(point);
            center(rows.get(5),"▼",AMBER);
            for(int pos=center-2;pos<=center+2;pos++){
                int x=128+(int)Math.round((pos-point)*82);
                if(x<4 || x+76>328) continue;
                boolean onMarker=pos==center;
                int index=pos==16?s.skin:Math.floorMod(pos,BattlePass.SKINS.size());
                var skin=BattlePass.SKINS.get(index);
                rows.get(6).stamp(FONT,onMarker?'\ue326':'\ue325',76,x);
                rows.get(7).stamp(FONT,(char)(0xe330+index),64,x+6);
                rows.get(10).moveTo(x+(76-FontWidths.width(skin.label()))/2).text(skin.label(),INK);
                rows.get(11).stamp(FONT,'\ue327',68,x+4,TextColor.color(skin.color()));
            }
            center(rows.get(12),"▲",AMBER);
            DialogLine legend=rows.get(16).moveTo(37);
            for(int i:new int[]{0,2,5,6}){
                var rarity=BattlePass.SKINS.get(i);
                legend.glyph(FONT,'\ue378',3,TextColor.color(rarity.color()),null,null).shift(3)
                        .text(rarity.rarity(),NOTE).shift(12);
            }
        } else {
            var skin=s.opened.skin();
            TextColor color=TextColor.color(skin.color());
            rows.get(4).stamp(FONT,'\ue3f0',196,68,color);
            rows.get(5).stamp(FONT,(char)(0xe340+s.skin),156,88);
            rows.get(11).moveTo(132).glyph(FONT,'\ue327',68,color,null,null);
            center(rows.get(12),skin.rarity(),color);
            rows.get(14).stamp(FONT,(char)(0xe3f1+s.skin),192,70);
            center(rows.get(16),s.opened.duplicate()?"重複補償  5,000 ₽":"スキン解放  /  対応銃5種",OK);
        }
        return rows;
    }

    private void opening(Player player,Session s) {
        boolean reveal=s.openingTick>=66;
        List<DialogLine> rows=openingLines(s);
        Runnable next=reveal?()->{s.opened=null;show(player,s);}:()->finish(player,s);
        BattlePass.Opened opened=s.opened;
        ActionButton action=ActionButton.create(Component.text(reveal?"確認":"演出をスキップ"),null,148,
                DialogAction.customClick((response,audience)->{
                    if(!(audience instanceof Player clicked)||!clicked.getUniqueId().equals(player.getUniqueId())) return;
                    onMainThread(()->{
                        if(sessions.get(player.getUniqueId())==s&&s.opened==opened&&pass.canOpen(player)) next.run();
                    });
                },ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build()));
        dialog(player,rewardName(s.guaranteed?-1:0),List.of(paper(rows)),List.of(action),null,false);
    }

    private static void panel(DialogLine line,int glyph) {
        for(int i=0;i<3;i++) line.stamp(FONT,(char)(glyph+i),108,4+i*108);
    }
    private static void center(DialogLine line,String value,TextColor color) {
        line.moveTo((WIDTH-FontWidths.width(value))/2).text(value,color);
    }
    private static void actionChip(DialogLine line,int x,String text,ClickEvent click) {
        line.moveTo(x).box(text,TerminalFont.BOX_TAB_ON,DARK,click,null);
    }
    private static char smallReward(int reward) {
        return (char)(reward>0?0xe3d9:reward==0?0xe3d7:0xe3d8);
    }
    private static char taskIcon(BattlePass.Metric metric) {
        return (char)(0xe3d0+switch(metric) {
            case SEARCH -> 0; case EXTRACT -> 1; case FACTORY,COAST -> 2;
            case MED -> 3; case FOOD -> 4; case SCAV -> 5; case ELECTRONICS -> 6;
        });
    }
    private static String moneyXp(int value) { return String.format(Locale.ROOT,"%,d XP",value); }
    private static DialogLine line(){return TerminalFont.line();}
    private static List<DialogLine> rows(int n){
        List<DialogLine> rows=new ArrayList<>(n);
        for(int i=0;i<n;i++) rows.add(line());
        return rows;
    }
    private static List<DialogLine> row(boolean ready,boolean done) {
        List<DialogLine> rows=rows(3);
        for(int i=0;i<3;i++){
            char art=(char)(ready?TerminalFont.PLATE_REPORT_BASE+i:done?TerminalFont.PLATE_DONE_BASE+i:TerminalFont.PLATE_BASE+i);
            rows.getFirst().stamp(ready||done?TerminalFont.QUEST_FONT:TerminalFont.TRADER_FONT,art,100,28+100*i);
        }
        return rows;
    }
    static Component content(List<DialogLine> rows) {
        return Component.join(JoinConfiguration.newlines(),rows.stream().map(r->r.moveTo(WIDTH).build()).toList());
    }
    private static DialogBody paper(List<DialogLine> rows){
        return DialogBody.plainMessage(content(rows),WIDTH+8);
    }
    private static void dialog(Player player,String title,List<DialogBody> body,List<ActionButton> buttons,ActionButton close,boolean escape){
        DialogBase base=DialogBase.builder(Component.text(title)).body(body).pause(false).canCloseWithEscape(escape)
                .afterAction(DialogBase.DialogAfterAction.NONE).build();
        DialogType type;
        if(buttons.size()==1) {
            type=close==null?DialogType.notice(buttons.getFirst()):DialogType.confirmation(buttons.getFirst(),close);
        } else type=DialogType.multiAction(buttons,close,buttons.size());
        player.showDialog(Dialog.create(b->b.empty().base(base).type(type)));
    }
    private static String two(int value){return String.format(Locale.ROOT,"%02d",value);}
    private static String money(int value){return String.format(Locale.ROOT,"%,d ₽",value);}
    private static String rewardName(int value){return value>0?money(value):value==0?"スキンクレート":"未所持確定クレート";}
    private static char rewardGlyph(int value){return (char)(value>0?0xe320:value==0?0xe321:0xe322);}
}

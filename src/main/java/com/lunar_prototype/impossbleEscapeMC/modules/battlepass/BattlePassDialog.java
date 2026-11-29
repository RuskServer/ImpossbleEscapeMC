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
    private enum Tab { REWARDS, TASKS, CRATES }
    private final JavaPlugin plugin;
    private final BattlePass pass;
    private final Map<UUID,Session> sessions=new HashMap<>();

    private static final class Session {
        final Runnable back;
        Tab tab;
        int left;
        int selected;
        int week;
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
        var body=new ArrayList<DialogBody>();
        body.add(paper(header(player,s,p)));
        List<ActionButton> buttons=switch(s.tab) {
            case REWARDS -> rewards(player,s,p,body);
            case TASKS -> tasks(player,s,p,body);
            case CRATES -> crates(player,s,p,data,body);
        };
        dialog(player,"PDA − バトルパス",body,buttons,button(player,s,"閉じる",148,()->close(player,s)),true);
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
        bar.moveTo(14).glyph(TerminalFont.QUEST_FONT,(char)(TerminalFont.BAR_BASE+step),80,null,null)
                .textRight(!pass.active()?"シーズン終了":level==20?"全ティア到達":"次まで "+(need-gained)+" XP",AMBER,314);
        DialogLine tabs=rows.get(4).moveTo(12);
        int pending=level-p.claimedTiers.size(), ready=pass.readyTasks(player);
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

    private List<ActionButton> rewards(Player player,Session s,PassProgress p,List<DialogBody> body) {
        List<DialogLine> rows=rows(11);
        for(int i=0;i<3;i++) rows.getFirst().stamp(FONT,(char)(0xe300+i),108,4+i*108);
        rows.getFirst().moveTo(13).text("SUPPLY TRACK  "+two(s.left)+"–"+two(s.left+4)+"/20",INK);
        for(int i=0;i<5;i++) {
            int tier=s.left+i, x=34+55*i, reward=BattlePass.REWARDS[tier-1];
            boolean done=p.claimedTiers.contains(tier), ready=BattlePass.tierReady(p,tier);
            TextColor color=done?OK:ready?AMBER:DIM;
            ClickEvent select=click(player,s,()->{s.selected=tier;show(player,s);});
            Component hint=Component.text("TIER "+two(tier)+"  "+rewardName(reward));
            rows.get(2).moveTo(x).glyph(FONT,(char)(done?0xe310:ready?0xe311:0xe312),52,select,hint);
            if(s.selected==tier) rows.get(2).stamp(FONT,'\ue313',56,x-2);
            rows.get(3).moveTo(x+5).text(two(tier),color,select,hint);
            rows.get(4).moveTo(x+8).glyph(FONT,rewardGlyph(reward),36,ready||done?net.kyori.adventure.text.format.NamedTextColor.WHITE:DIM,select,hint);
            String shortName=reward>0?money(reward):reward==0?"クレート":"確定箱";
            rows.get(7).moveTo(x+(52-FontWidths.width(shortName))/2).text(shortName,color,select,hint);
            String status=done?"受領済":ready?"受領可":"未到達";
            rows.get(8).moveTo(x+(52-FontWidths.width(status))/2).text(status,color,select,hint);
        }
        body.add(paper(rows));
        int tier=s.selected, reward=BattlePass.REWARDS[tier-1];
        boolean ready=BattlePass.tierReady(p,tier);
        String description=reward>0?"所持金へ加算":reward==0?"武器スキンを抽選・重複時は5,000 ₽":"未解放の武器スキン1種を確定で解放";
        body.add(paper(List.of(line().moveTo(12).text("TIER "+two(tier)+"  "+rewardName(reward),AMBER),
                line().moveTo(12).text(description,NOTE))));
        return List.of(button(player,s,"前へ",96,s.left>1?()->page(player,s,-1):null),
                button(player,s,"受け取る",96,ready?()->{pass.claimTier(player,tier);show(player,s);}:null),
                button(player,s,"次へ",96,s.left<16?()->page(player,s,1):null));
    }

    private void page(Player player,Session s,int direction) {
        s.left=Math.clamp(s.left+direction*5,1,16);
        s.selected=s.left;
        show(player,s);
    }

    private List<ActionButton> tasks(Player player,Session s,PassProgress p,List<DialogBody> body) {
        DialogLine filters=line().moveTo(12);
        for(int i=0;i<=pass.week();i++) {
            int week=i;
            String label=week==0?"デイリー":"第"+week+"週";
            boolean active=week==s.week;
            filters.box(TerminalFont.TRADER_FONT,TerminalFont.boxGlyph(label,active?1:0),TerminalFont.boxArtWidth(label),
                    label,active?DARK:AMBER,active,click(player,s,()->{s.week=week;show(player,s);}),null).shift(4);
        }
        body.add(paper(List.of(filters,line())));
        List<BattlePass.Task> available=pass.tasks().stream().filter(t->t.week()==s.week).toList();
        for(var task:available) {
            boolean ready=BattlePass.ready(p,task),done=p.claimedTasks.contains(task.key());
            List<DialogLine> row=row(ready,done);
            row.get(0).moveTo(16).text(task.label(),done?DIM:INK);
            row.get(1).moveTo(16).text(p.tasks.getOrDefault(task.key(),0)+" / "+task.goal(),ready?OK:NOTE)
                    .moveTo(93).text("+"+task.xp()+" XP",AMBER);
            if(ready) {
                String day=p.day;
                row.get(1).moveTo(245).controlBox("受け取る",false,AMBER,click(player,s,()->{
                    pass.claimTasks(player,task.key(),day);show(player,s);
                }),null);
            } else row.get(1).textRight(done?"受領済":"進行中",done?OK:NOTE,311);
            body.add(paper(row));
        }
        String day=p.day;
        return List.of(button(player,s,"まとめて受取",148,pass.readyTasks(player)>0
                ?()->{pass.claimTasks(player,null,day);show(player,s);}:null));
    }

    private List<ActionButton> crates(Player player,Session s,PassProgress p,PlayerData data,List<DialogBody> body) {
        for(int i=0;i<2;i++){
            boolean guaranteed=i==1;
            int count=guaranteed?p.guaranteedCrates:p.crates;
            List<DialogLine> row=row(count>0,false);
            row.get(0).moveTo(16).text(rewardName(guaranteed?-1:0),INK).textRight("所持 "+count+"個",AMBER,311);
            String hint=guaranteed?"未解放の柄を1種解放":"全7柄から抽選・重複時は5,000 ₽";
            if(guaranteed&&count>0&&BattlePass.SKINS.stream().allMatch(skin->data.hasGunSkin(skin.id()))) {
                hint="全柄解放済み・クレートは保管";
            }
            row.get(1).moveTo(16).text(hint,NOTE);
            body.add(paper(row));
        }
        List<DialogLine> skins=rows(6);
        for(int i=0;i<BattlePass.SKINS.size();i++){
            int index=i;
            var skin=BattlePass.SKINS.get(i);
            int column=i/4, y=i%4;
            skins.get(y).moveTo(14+column*158).text(skin.label(),TextColor.color(skin.color()),
                    click(player,s,()->{s.skin=index;show(player,s);}),Component.text(skin.rarity()));
            skins.get(y).moveTo(109+column*158).text(data.hasGunSkin(skin.id())?"解放済":"未解放",data.hasGunSkin(skin.id())?OK:DIM);
        }
        var selected=BattlePass.SKINS.get(s.skin);
        skins.get(5).moveTo(13).text(selected.label()+"  /  "+selected.rarity(),TextColor.color(selected.color()));
        body.add(paper(skins));
        List<DialogLine> art=rows(7);
        art.getFirst().stamp(FONT,(char)(0xe340+s.skin),156,88);
        body.add(paper(art));
        boolean canGuarantee=p.guaranteedCrates>0 && BattlePass.SKINS.stream().anyMatch(skin->!data.hasGunSkin(skin.id()));
        return List.of(button(player,s,"クレート開封",148,p.crates>0?()->openCrate(player,s,false):null),
                button(player,s,"確定クレート開封",148,canGuarantee?()->openCrate(player,s,true):null));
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

    private void opening(Player player,Session s) {
        List<DialogLine> rows=rows(14);
        boolean reveal=s.openingTick>=66;
        if(s.openingTick<12){
            rows.get(2).stamp(FONT,s.guaranteed?'\ue324':'\ue323',72,130);
            rows.get(9).moveTo(132).text("封印を解除中",AMBER);
        } else if(!reveal){
            double point=reelPosition(s.openingTick);
            int center=(int)Math.round(point);
            rows.get(1).moveTo((WIDTH-FontWidths.width("▼"))/2).text("▼",AMBER);
            for(int pos=center-2;pos<=center+2;pos++){
                int x=128+(int)Math.round((pos-point)*82);
                if(x<4 || x+76>328) continue;
                boolean onMarker=pos==center;
                int index=pos==16?s.skin:Math.floorMod(pos,BattlePass.SKINS.size());
                var skin=BattlePass.SKINS.get(index);
                rows.get(3).stamp(FONT,onMarker?'\ue326':'\ue325',76,x);
                rows.get(4).stamp(FONT,(char)(0xe330+index),64,x+6);
                rows.get(7).moveTo(x+(76-FontWidths.width(skin.label()))/2).text(skin.label(),INK);
                rows.get(8).stamp(FONT,'\ue327',68,x+4,TextColor.color(skin.color()));
            }
            rows.get(10).moveTo(136).text("スキン照合中",AMBER);
        } else {
            var skin=s.opened.skin();
            TextColor color=TextColor.color(skin.color());
            rows.get(2).stamp(FONT,(char)(0xe340+s.skin),156,88);
            rows.get(9).moveTo(132).glyph(FONT,'\ue327',68,color,null,null);
            rows.get(10).moveTo((WIDTH-FontWidths.width(skin.rarity()))/2).text(skin.rarity(),color);
            rows.get(11).moveTo((WIDTH-FontWidths.width(skin.label()))/2).text(skin.label(),INK);
            rows.get(12).moveTo(105).text(s.opened.duplicate()?"重複補償  5,000 ₽":"スキン解放  /  対応銃5種",OK);
        }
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
            rows.getFirst().stamp(ready||done?TerminalFont.QUEST_FONT:TerminalFont.TRADER_FONT,art,100,12+100*i);
        }
        return rows;
    }
    private static DialogBody paper(List<DialogLine> rows){
        return DialogBody.plainMessage(Component.join(JoinConfiguration.newlines(),
                rows.stream().map(r->r.moveTo(WIDTH).build()).toList()),WIDTH+8);
    }
    private static void dialog(Player player,String title,List<DialogBody> body,List<ActionButton> buttons,ActionButton close,boolean escape){
        DialogBase base=DialogBase.builder(Component.text(title)).body(body).pause(false).canCloseWithEscape(escape)
                .afterAction(DialogBase.DialogAfterAction.NONE).build();
        player.showDialog(Dialog.create(b->b.empty().base(base).type(DialogType.multiAction(buttons,close,buttons.size()))));
    }
    private static String two(int value){return String.format(Locale.ROOT,"%02d",value);}
    private static String money(int value){return String.format(Locale.ROOT,"%,d ₽",value);}
    private static String rewardName(int value){return value>0?money(value):value==0?"スキンクレート":"未所持確定クレート";}
    private static char rewardGlyph(int value){return (char)(value>0?0xe320:value==0?0xe321:0xe322);}
}

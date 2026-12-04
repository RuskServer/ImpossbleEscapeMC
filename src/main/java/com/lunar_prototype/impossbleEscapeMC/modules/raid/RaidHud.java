package com.lunar_prototype.impossbleEscapeMC.modules.raid;

import com.lunar_prototype.impossbleEscapeMC.gui.RadioSubtitlePage;
import java.util.function.Supplier;

import com.lunar_prototype.impossbleEscapeMC.ImpossbleEscapeMC;
import com.lunar_prototype.impossbleEscapeMC.modules.core.PlayerData;
import com.lunar_prototype.impossbleEscapeMC.modules.core.PlayerDataModule;
import com.lunar_prototype.impossbleEscapeMC.modules.quest.ActiveQuest;
import com.lunar_prototype.impossbleEscapeMC.modules.quest.QuestDefinition;
import com.lunar_prototype.impossbleEscapeMC.modules.quest.QuestModule;
import com.lunar_prototype.impossbleEscapeMC.modules.quest.component.impl.ReachLocationObjective;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * レイド中の HUD: 画面の中央上にコンパス (向いている方位と、今回のレイドの脱出地点・タスクの地点の方角・距離)、右上に残り時間。
 * <p>
 * プレイヤーごとの白いボスバーの題名に、リソースパックのフォント iem:hud の文字を並べて描く
 * (文字・幅・空白は IEM_shader/tools/hud_compass.py と同じ。白いボスバーのバーはパックで透明にしてある)。
 * <ul>
 *   <li>帯は幅 {@link #STRIP} GUI px、1 px = 1°で、向いている方位の左右 90°を映す</li>
 *   <li>脱出地点は非常口の看板の印と距離。帯の外 (後ろ側) は端に矢印で出す。PDA の設定で消せる ({@link PlayerData#isHideExtractMarkers})</li>
 *   <li>タスクの地点 (受けているクエストの、まだ着いていない到達の目標で、このワールドの物) は琥珀色の菱形の印と距離。
 *       出し方・消し方は脱出地点と同じ</li>
 *   <li>残り時間は決まった色 ({@link #TIMER}) で、帯の中央の少し左で終わるように書く。
 *       文字のシェーダー (text.vsh) がその色の文字を画面の幅の半分だけ右へずらすので、右上の隅に来る</li>
 * </ul>
 * 向きはサーバーが知っている向きなので、振り向くと回線の遅れの分だけ遅れて付いてくる
 */
final class RaidHud {

    private static final Key FONT = Key.key("iem", "hud");
    static final int STRIP = 361;
    private static final int CENTER = STRIP / 2;
    /** 方位の文字・印をこれより外 (中央から何度) には描かない (帯の端で切れないように) */
    private static final int VISIBLE = 86;
    /** 残り時間の右端と画面の右端の間 (GUI px) */
    private static final int TIMER_MARGIN = 6;
    private static final int UPDATE_TICKS = 2;
    /** 残り時間を赤くする残り秒数 */
    private static final int WARN_SECONDS = 120;

    // 文字と幅 (hud_compass.py の GLYPHS と同じ)。クライアントは 幅 + 1 だけ進める
    private static final char BG = '', TICK = '', CENTER_MARK = '', EXTRACT = '',
            EDGE_LEFT = '', EDGE_RIGHT = '', DIGIT_0 = '', METER = '';
    private static final char QUEST = '', QUEST_EDGE_LEFT = '', QUEST_EDGE_RIGHT = '', QUEST_DIGIT_0 = '',
            QUEST_METER = '';
    /** 45°ごとの方位の文字と幅 (N, NE, E, SE, S, SW, W, NW) */
    private static final char[] DIRECTION = {'', '', '', '', '', '', '', ''};
    private static final int[] DIRECTION_WIDTH = {5, 8, 5, 7, 5, 9, 5, 10};
    private static final int TICK_WIDTH = 1, CENTER_WIDTH = 3, EXTRACT_WIDTH = 11, QUEST_WIDTH = 9, EDGE_WIDTH = 4, DIGIT_WIDTH = 3,
            METER_WIDTH = 5;

    /** 印の種類 (印・帯の端の矢印・距離の数字の文字) */
    private record Marker(char mark, int width, char edgeLeft, char edgeRight, char digit0, char meter) {
    }

    private static final Marker EXTRACT_MARKER = new Marker(EXTRACT, EXTRACT_WIDTH, EDGE_LEFT, EDGE_RIGHT, DIGIT_0, METER);
    private static final Marker QUEST_MARKER = new Marker(QUEST, QUEST_WIDTH, QUEST_EDGE_LEFT, QUEST_EDGE_RIGHT, QUEST_DIGIT_0, QUEST_METER);
    /** 空白の文字: +2^i が U+E500+i、-2^i が U+E510+i (i = 0..8) */
    private static final char SPACE_POSITIVE = '', SPACE_NEGATIVE = '';

    /** 残り時間の色 (文字, 影)。text.vsh がこの色の文字を右へずらす */
    private static final TextColor TIMER = TextColor.color(240, 240, 241);
    private static final ShadowColor TIMER_SHADOW = ShadowColor.shadowColor(60, 60, 61, 255);
    private static final TextColor TIMER_WARN = TextColor.color(255, 80, 65);
    private static final ShadowColor TIMER_WARN_SHADOW = ShadowColor.shadowColor(63, 20, 17, 255);

    private static final Style HUD = Style.empty().font(FONT).color(TextColor.color(233,232,231)).shadowColor(ShadowColor.none());
    private static final Style HUD_NO_SHADOW = HUD.shadowColor(ShadowColor.none());
    /** 文字シェーダーが左上へ移すための専用色。絵の色はシェーダーで白へ戻す。 */
    private static final Style HINT = HUD.color(TextColor.color(233, 234, 235)).shadowColor(ShadowColor.none());

    private final ImpossbleEscapeMC plugin;
    private final PlayerDataModule playersData;
    private final Supplier<QuestModule> questService;
    private final RaidMap map;
    private final RaidRadio radio;
    private final List<RaidMap.ExtractionPoint> extractions;
    private final Map<UUID, BossBar> bars = new HashMap<>();
    private final Map<UUID, Integer> captionRows = new HashMap<>();
    private BukkitTask task;
    private int timeLeft;

    RaidHud(ImpossbleEscapeMC plugin, RaidMap map, List<RaidMap.ExtractionPoint> extractions,RaidRadio radio,PlayerDataModule playersData,Supplier<QuestModule> questService) {
        this.radio=radio;
        this.plugin = plugin;
        this.playersData = playersData;
        this.questService = questService;
        this.map = map;
        this.extractions = extractions;
    }

    void show(Player player) {
        BossBar bar = bars.computeIfAbsent(player.getUniqueId(),
                id -> BossBar.bossBar(Component.empty(), 0f, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS));
        update(player, bar);
        player.showBossBar(bar);
        if (task == null) task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    void hide(Player player) {
        if(radio!=null)radio.remove(player);
        captionRows.remove(player.getUniqueId());
        BossBar bar = bars.remove(player.getUniqueId());
        if (bar != null) player.hideBossBar(bar);
    }

    /** 全員から外して止める */
    void stop() {
        for (Map.Entry<UUID, BossBar> entry : bars.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) {player.hideBossBar(entry.getValue());if(radio!=null)radio.remove(player); }
        }
        bars.clear();
        captionRows.clear();
        if(radio!=null)radio.clear();
        if (task != null) task.cancel();
        task = null;
    }

    void setTimeLeft(int seconds) {
        this.timeLeft = Math.max(0, seconds);
    }

    private void tick() {
        for (Map.Entry<UUID, BossBar> entry : bars.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null && (Bukkit.getCurrentTick()%UPDATE_TICKS==0 || radio!=null&&radio.bossFrame(player)>=0)) update(player, entry.getValue());
        }
    }

    private void update(Player player, BossBar bar) {
        if(radio!=null)radio.tick(player);
        Component title = title(player);
        if (!title.equals(bar.name())) bar.name(title);
    }

    private Component title(Player player) {
        Location here = player.getLocation();
        List<double[]> targets = new ArrayList<>();
        List<double[]> quests = new ArrayList<>();
        PlayerData data = playerData(player);
        if (data == null || !data.isHideExtractMarkers()) {
            for (RaidMap.ExtractionPoint point : extractions) {
                Location target = point.getLocation(map.getWorldName());
                if (target != null && target.getWorld() == here.getWorld()) {
                    targets.add(new double[]{target.getX() - here.getX(), target.getZ() - here.getZ()});
                }
            }
            if (data != null) collectQuestTargets(data, here, quests);
        }
        RadioSubtitlePage caption = RaidCaption.current(player, plugin);
        UUID id = player.getUniqueId();
        boolean inSearch = com.lunar_prototype.impossbleEscapeMC.loot.SearchGUI.setRadioSubtitle(player, caption);
        if (caption == null) captionRows.remove(id);
        else if (inSearch) {
            captionRows.put(id, player.getOpenInventory().getTopInventory().getSize() / 9);
            caption = null;
        }
        return compose(here.getYaw(), targets, quests, timeLeft,
                OperationHintHud.raidHint(player, plugin),radio==null?-1:radio.frame(player),radio==null?null:radio.zoneName(player),radio==null?-1:radio.bossFrame(player),radio==null?null:radio.bossName(player),caption,captionRows.getOrDefault(id, 3));
    }

    /** 受けているクエストの、まだ着いていない到達の目標のうち、このワールドの物への水平の差 {dx, dz} */
    private void collectQuestTargets(PlayerData data, Location here, List<double[]> out) {
        QuestModule quests = questService.get();
        if (quests == null) return;
        String world = here.getWorld().getName();
        for (ActiveQuest active : data.getActiveQuests().values()) {
            QuestDefinition def = quests.getQuest(active.getQuestId());
            if (def == null) continue;
            for (int i = 0; i < def.getObjectives().size(); i++) {
                if (def.getObjectives().get(i) instanceof ReachLocationObjective reach && !reach.isCompleted(active, i)
                        && world.equalsIgnoreCase(reach.getWorldName())) {
                    out.add(new double[]{reach.getX() - here.getX(), reach.getZ() - here.getZ()});
                }
            }
        }
    }

    /**
     * 題名を組み立てる。
     *
     * @param yaw      マイクラの yaw (0 = 南、90 = 西)
     * @param targets  脱出地点への水平の差 {dx, dz}
     * @param quests   タスクの地点への水平の差 {dx, dz}
     * @param timeLeft 残り秒数
     */
    static Component compose(double yaw, List<double[]> targets, List<double[]> quests, int timeLeft) {
        return compose(yaw, targets, quests, timeLeft, null);
    }

    static Component compose(double yaw, List<double[]> targets, List<double[]> quests, int timeLeft,
                             OperationHintHud.Hint hint) {
        return compose(yaw,targets,quests,timeLeft,hint,-1);
    }

    static Component compose(double yaw,List<double[]> targets,List<double[]> quests,int timeLeft,
                             OperationHintHud.Hint hint,int alertFrame) {
        return compose(yaw,targets,quests,timeLeft,hint,alertFrame,null);
    }

    static Component compose(double yaw,List<double[]> targets,List<double[]> quests,int timeLeft,
                             OperationHintHud.Hint hint,int alertFrame,String zoneName) {
        return compose(yaw,targets,quests,timeLeft,hint,alertFrame,zoneName,-1,null);
    }
    static Component compose(double yaw,List<double[]> targets,List<double[]> quests,int timeLeft,
                             OperationHintHud.Hint hint,int alertFrame,String zoneName,int bossFrame,String bossName) {
        return compose(yaw,targets,quests,timeLeft,hint,alertFrame,zoneName,bossFrame,bossName,null,3);
    }

    private static Component compose(double yaw,List<double[]> targets,List<double[]> quests,int timeLeft,
                             OperationHintHud.Hint hint,int alertFrame,String zoneName,int bossFrame,String bossName,RadioSubtitlePage caption,int rows) {
        Line line = new Line();
        // アトラスの上限に合わせて左右に分割する。
        line.glyph(0, BG, 180, HUD_NO_SHADOW);
        line.glyph(180, (char)0xE43F, 181, HUD_NO_SHADOW);

        // 方位: 0 = 北 (-z)、時計回り
        double heading = wrap360(yaw + 180.0);
        for (int angle = 0; angle < 360; angle += 15) {
            double rel = wrap180(angle - heading);
            if (Math.abs(rel) > VISIBLE) continue;
            int x = CENTER + (int) Math.round(rel * 2.0);
            if (angle % 45 == 0) {
                int i = angle / 45;
                line.glyph(x - DIRECTION_WIDTH[i] / 2, DIRECTION[i], DIRECTION_WIDTH[i], HUD);
            } else {
                line.glyph(x, TICK, TICK_WIDTH, HUD);
            }
        }
        line.glyph(CENTER - CENTER_WIDTH / 2, CENTER_MARK, CENTER_WIDTH, HUD_NO_SHADOW);

        // 脱出地点を後に描いて、重なった時は上に出す
        for (double[] target : quests) marker(line, heading, target, QUEST_MARKER);
        for (double[] target : targets) marker(line, heading, target, EXTRACT_MARKER);

        timer(line, Math.max(0, timeLeft));
        if (hint != null) hint(line, hint);
        if(alertFrame>=0&&alertFrame<12) {
            Style alert=Style.empty().font(Key.key("iem","radio_alert")).color(TextColor.color(233,235,236)).shadowColor(ShadowColor.none());
            // 440pxの画像は256pxの文字アトラスに収まらないため、左右220pxずつ（表示110px）で描く。
            line.glyph(CENTER-110,(char)(0xE000+alertFrame),110,alert);
            line.glyph(CENTER,(char)(0xE020+alertFrame),110,alert);
            if (zoneName != null && !zoneName.isBlank()) {
                String label=com.lunar_prototype.impossbleEscapeMC.util.FontWidths.truncate(zoneName,220);
                int width=com.lunar_prototype.impossbleEscapeMC.util.FontWidths.width(label);
                Style style=Style.empty().color(TextColor.color(233,236,237)).shadowColor(ShadowColor.none());
                line.text(CENTER-width/2,label,width,style);
            }
        }
        if(bossFrame>=0&&bossFrame<RaidBossAlertState.DURATION) {
            for(int tile=0;tile<6;tile++) {
                int column=tile%3,row=tile/3,width=column==2?128:256;
                Style art=Style.empty().font(Key.key("iem","boss_alert")).color(TextColor.color(232,row,240)).shadowColor(ShadowColor.none());
                line.glyph(CENTER-320+column*256,RaidBossAlertFrames.glyph(bossFrame,tile),width,art);
            }
            if(bossFrame>=30&&bossName!=null&&!bossName.isBlank()) {
                String label=com.lunar_prototype.impossbleEscapeMC.util.FontWidths.truncate(bossName,125);
                int width=com.lunar_prototype.impossbleEscapeMC.util.FontWidths.width(label);
                Style name=Style.empty().font(Key.key("minecraft","default")).color(TextColor.color(232,bossFrame,239)).shadowColor(ShadowColor.none());
                line.text(CENTER-width/2,label,width,name);
            }
        }
        if (caption != null) {
            Style style = Style.empty().font(caption.font(false))
                    .color(TextColor.color(231, 220 + rows, 238)).shadowColor(ShadowColor.none());
            for (int side = 0; side < 2; side++) {
                int width = RadioSubtitlePage.HALF_WIDTH;
                line.glyph(CENTER - width + side * width, caption.glyph(0, side), width, style);
            }
        }
        line.moveTo(STRIP);
        return line.build();
    }

    static Component lobbyHintTitle() {
        Line line = new Line();
        hint(line, OperationHintHud.LOBBY);
        line.moveTo(STRIP);
        return line.build();
    }

    private static void hint(Line line, OperationHintHud.Hint hint) {
        line.glyph(CENTER + 8, hint.glyph(), hint.width(), HINT);
    }

    /** 地点の印と距離。帯の外 (後ろ側) は端に矢印 */
    private static void marker(Line line, double heading, double[] target, Marker marker) {
        double bearing = Math.toDegrees(Math.atan2(target[0], -target[1]));
        double rel = wrap180(bearing - heading);
        int x;
        if (Math.abs(rel) <= VISIBLE) {
            x = CENTER + (int) Math.round(rel * 2.0);
            line.glyph(x - marker.width() / 2, marker.mark(), marker.width(), HUD);
        } else if (rel < 0) {
            x = 2;
            line.glyph(0, marker.edgeLeft(), EDGE_WIDTH, HUD);
        } else {
            x = STRIP - 3;
            line.glyph(STRIP - EDGE_WIDTH, marker.edgeRight(), EDGE_WIDTH, HUD);
        }
        distance(line, x, (int) Math.round(Math.hypot(target[0], target[1])), marker);
    }

    /** 印の下に距離 (m) を中央揃えで書く (帯からはみ出さない) */
    private static void distance(Line line, int x, int meters, Marker marker) {
        String digits = Integer.toString(Math.min(meters, 9999));
        int width = digits.length() * (DIGIT_WIDTH + 1) + METER_WIDTH;
        int left = Math.max(0, Math.min(STRIP - width, x - width / 2));
        for (char c : digits.toCharArray()) {
            line.glyph(left, (char) (marker.digit0() + (c - '0')), DIGIT_WIDTH, HUD);
            left += DIGIT_WIDTH + 1;
        }
        line.glyph(left, marker.meter(), METER_WIDTH, HUD);
    }

    /** 残り時間 (バニラのフォントの数字は幅 5 + 1、コロンは 1 + 1)。帯の中央の TIMER_MARGIN 左で終わる */
    private static void timer(Line line, int timeLeft) {
        String text = String.format("%02d:%02d", timeLeft / 60, timeLeft % 60);
        int width = 0;
        for (char c : text.toCharArray()) width += c == ':' ? 2 : 6;
        boolean warn = timeLeft <= WARN_SECONDS;
        Style style = Style.empty().color(warn ? TIMER_WARN : TIMER).shadowColor(warn ? TIMER_WARN_SHADOW : TIMER_SHADOW);
        // 題名は画面の中央に描かれる。帯の中央が画面の中央なので、ここから半画面右へずらすと右端から TIMER_MARGIN の所で終わる
        line.text(CENTER + 1 - TIMER_MARGIN - width, text, width, style);
    }

    private PlayerData playerData(Player player) {
        PlayerDataModule module = playersData;
        return module != null ? module.getPlayerData(player.getUniqueId()) : null;
    }

    private static double wrap360(double degrees) {
        double d = degrees % 360.0;
        return d < 0 ? d + 360.0 : d;
    }

    private static double wrap180(double degrees) {
        double d = wrap360(degrees);
        return d > 180.0 ? d - 360.0 : d;
    }

    /** 文字を GUI px の位置に並べる (位置は空白の文字で合わせる) */
    private static final class Line {
        private final List<Component> parts = new ArrayList<>();
        private int cursor;

        void glyph(int x, char glyph, int width, Style style) {
            text(x, String.valueOf(glyph), width + 1, style);
        }

        /** advance: 書いた後に進む幅 */
        void text(int x, String text, int advance, Style style) {
            moveTo(x);
            parts.add(Component.text(text, style));
            cursor += advance;
        }

        void moveTo(int x) {
            int delta = x - cursor;
            if (delta == 0) return;
            StringBuilder spaces = new StringBuilder();
            char base = delta > 0 ? SPACE_POSITIVE : SPACE_NEGATIVE;
            int n = Math.abs(delta);
            for (int i = 8; i >= 0; i--) {
                while (n >= (1 << i)) {
                    spaces.append((char) (base + i));
                    n -= 1 << i;
                }
            }
            parts.add(Component.text(spaces.toString(), HUD));
            cursor = x;
        }

        Component build() {
            TextComponent.Builder builder = Component.text();
            parts.forEach(builder::append);
            return builder.build();
        }
    }
}

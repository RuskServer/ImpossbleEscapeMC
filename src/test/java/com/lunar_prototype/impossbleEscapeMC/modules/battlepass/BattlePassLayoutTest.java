package com.lunar_prototype.impossbleEscapeMC.modules.battlepass;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.lunar_prototype.impossbleEscapeMC.gui.DialogLine;
import com.lunar_prototype.impossbleEscapeMC.modules.core.PlayerData;
import com.lunar_prototype.impossbleEscapeMC.testing.FontData;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.*;

@Tag("font-data")
@ExtendWith(FontData.class)
final class BattlePassLayoutTest {
    @Test void allPanelsFitTheVanillaDialogBody() throws Exception {
        MockBukkit.mock();
        try {
            var plugin=MockBukkit.createMockPlugin();
            plugin.getConfig().set("battle-pass.season-start",LocalDate.now(ZoneId.of("Asia/Tokyo")).minusDays(22).toString());
            BattlePass pass=new BattlePass(plugin,null,()->null);
            pass.start();
            BattlePassDialog screen=new BattlePassDialog(plugin,pass);
            PlayerData data=new PlayerData(UUID.randomUUID());
            PassProgress progress=pass.progress(data);
            progress.xp=4240;
            progress.claimedTiers.addAll(List.of(1,2,3,4));
            progress.crates=1;
            progress.tasks.put("d:search",3);
            progress.tasks.put("d:extract",1);
            List<Map<String,Object>> dump=new ArrayList<>();
            for(var tab:BattlePassDialog.Tab.values()) {
                var session=new BattlePassDialog.Session(tab,5,()->{});
                session.left=4;
                session.skin=5;
                var lines=new ArrayList<DialogLine>();
                var footer=screen.layout(null,session,progress,data,lines);
                dump.add(panel("PDA − バトルパス",lines,List.of(footer.label(),"閉じる")));
                if(tab==BattlePassDialog.Tab.TASKS) {
                    session.taskOffset=4;
                    var paged=new ArrayList<DialogLine>();
                    var pagedFooter=screen.layout(null,session,progress,data,paged);
                    panel("PDA − バトルパス",paged,List.of(pagedFooter.label(),"閉じる"));
                }
            }
            var session=new BattlePassDialog.Session(BattlePassDialog.Tab.CRATES,5,()->{});
            session.skin=5;
            session.opened=new BattlePass.Opened(BattlePass.SKINS.get(5),false);
            for(int tick:new int[]{0,40,63,66}){
                session.openingTick=tick;
                dump.add(panel("クレート開封",screen.openingLines(session),List.of(tick==66?"確認":"演出をスキップ")));
            }
            String path=System.getProperty("iem.previewDirectory");
            if(path!=null) {
                Path out=Path.of(path);
                Files.createDirectories(out);
                Files.writeString(out.resolve("BattlePassLayoutTest.json"),new Gson().toJson(Map.of("screens",dump)));
            }
        } finally { MockBukkit.unmock(); }
    }

    private static Map<String,Object> panel(String title,List<DialogLine> lines,List<String> buttons) {
        assertTrue(lines.size()<=21,title+" has "+lines.size()+" lines");
        for(int i=0;i<lines.size();i++) {
            int max=lines.get(i).max;
            assertTrue(max<=332,title+" line "+i+" reaches "+max);
        }
        var json=GsonComponentSerializer.gson().serialize(BattlePassDialog.content(lines));
        return Map.of("title",title,"footer",buttons,"elements",
                List.of(Map.of("kind","text","width",340,"component",JsonParser.parseString(json))));
    }
}

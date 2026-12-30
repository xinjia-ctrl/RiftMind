package riftmind;

import riftmind.knowledge.Doc;

import java.io.IOException;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** 只接收复盘统计。自动复盘只在本机选择练习，避免后台产生云端费用。 */
@Service
public class ReviewCoach {
    public record Summary(String champion,String opponent,String role,int kills,int deaths,int assists,
                          int windowDeaths,int enemyObjectives,int drop,Integer csChange,
                          int previous,int previousEarly,boolean early) {}
    public record Advice(String title,String action,Doc source,String retrieval) {}
    public record Result(String mode,String patch,List<String> tools,Advice advice) {}
    private final CatalogStore store;
    private final Knowledge knowledge;
    public ReviewCoach(CatalogStore store,Knowledge knowledge) {
        this.store=store;
        this.knowledge=knowledge;
    }

    public Result review(Summary s) throws IOException {
        if (s.champion()==null || s.role()==null || !List.of("TOP","JUNGLE","MIDDLE","BOTTOM","UTILITY","").contains(s.role())
            || s.previous()<0 || s.previous()>50 || s.previousEarly()<0 || s.previousEarly()>s.previous()
            || s.drop()<0 || s.drop()>100000 || s.windowDeaths()<0 || s.windowDeaths()>s.deaths()
            || s.enemyObjectives()<0 || s.enemyObjectives()>100 || s.kills()<0 || s.deaths()<0 || s.assists()<0
            || (s.early() && s.deaths()==0))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var catalog=store.current();
        var ally=catalog.hero(s.champion());
        boolean pair=s.opponent()!=null && !s.opponent().isBlank() && !s.champion().equals(s.opponent());
        String enemy=pair ? catalog.hero(s.opponent()).name() : "";
        var scope=new CoachTools(knowledge,catalog);
        var tools=new ArrayList<String>();
        var candidates=new ArrayList<Advice>();
        boolean jungle="JUNGLE".equals(s.role());
        boolean farm=s.csChange()!=null && s.csChange()<0 && !"UTILITY".equals(s.role());
        boolean repeated=s.windowDeaths()>=2;
        boolean safety=repeated || (s.early() && !farm) || (s.previous()>=3 && s.previousEarly()*2>=s.previous());
        String focus=jungle ? "进河道前先看相邻两路能否支援，不能先到就保留撤退路线。赛后回看前两次进河道，记录独自先手的次数。" :
            "过河道前确认敌方打野位置，缺少视野时留好撤退技能。回看前两次过河，记录是否留有撤退技能。";
        if (farm && !safety) focus=jungle ? "抓人前先选好下一组野怪，没有机会就回到刷野路线。记录第一次抓人结束后多久重新开始刷野。" :
            "支援前看下一波兵线的位置，回线后记录漏掉的补刀。";
        if (repeated) focus=jungle
            ? "阵亡后再次进河道或野区前，先确认相邻队友能否先到。无人支援就换区，记录下一次阵亡是否发生在同一片野区。"
            : "阵亡回线后先等兵线靠近己方，确认对手位置再前压。记录接下来五分钟是否再次阵亡。";
        else if (farm && !safety && !jungle && s.windowDeaths()==0)
            focus="回看补刀差扩大时的兵线，有购买记录时对照购买前后。下局离开线上前先确认兵线去向，比较 5、10、15 分钟的补刀差。";
        String title=repeated ? "多次阵亡止损" : farm && !safety ? "发育节奏" : "进场与撤退";
        if (pair && !jungle) {
            add(scope,tools,candidates,"对线",ally.name()+"打"+enemy+(s.early()?"撤退":"六级"),
                List.of(ally.id(),s.opponent()),repeated ? title : "对位处理",focus);
        }
        add(scope,tools,candidates,"打法",ally.name()+"打法",List.of(ally.id()),
            title,focus);
        if (s.enemyObjectives()>0 || s.windowDeaths()>0 || !safety)
            add(scope,tools,candidates,"团战",ally.name()+"团战",List.of(ally.id()),
                s.enemyObjectives()>0 ? "资源团准备" : "团战进场",
                s.enemyObjectives()>0 ? "下次争夺资源前，先确认队友到场人数和入口视野，再决定接团还是换资源。回看第一次争夺，记录开团时双方到场人数。" :
                "下一次进场前先确认队友跟进距离，复盘时检查自己是否先于队友到场。");
        if (candidates.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (s.enemyObjectives()>0 && !safety && !farm && candidates.get(candidates.size()-1).source().kind().equals("团战"))
            Collections.rotate(candidates,1);
        return new Result("规则复盘",Knowledge.PATCH,tools,candidates.get(0));
    }

    private static void add(CoachTools scope,List<String> tools,List<Advice> choices,String kind,
                            String query,List<String> ids,String title,String action) {
        tools.add(kind);
        var result=scope.lookup(kind,query,ids);
        result.hits().stream().filter(d->d.hero().equals(ids.get(0)) &&
            (ids.size()==1 || ids.get(1).equals(d.other()))).findFirst()
            .ifPresent(d->choices.add(new Advice(title,action,d,result.mode())));
    }
}

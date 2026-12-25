package riftmind;

import java.io.IOException;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** 只接收复盘统计。模型从带有攻略依据的候选训练项中选一条。 */
@RestController
@RequestMapping("/api/v1/coach")
public class ReviewCoach {
    public record Summary(String champion,String opponent,String role,int kills,int deaths,int assists,
                          int windowDeaths,int enemyObjectives,int drop,Integer csChange,
                          int previous,int previousEarly,boolean early) {}
    public record Advice(String title,String action,Knowledge.Doc source,String retrieval) {}
    public record Result(String mode,String patch,List<String> tools,Advice advice) {}
    private final CatalogStore store;
    private final Knowledge knowledge;
    private final CoachModel model;
    public ReviewCoach(CatalogStore store,Knowledge knowledge,CoachModel model) {
        this.store=store;
        this.knowledge=knowledge;
        this.model=model;
    }

    @PostMapping("/review")
    public ResponseEntity<Result> review(@RequestBody Summary s) throws IOException {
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
        boolean safety=(s.early() && !farm) || (s.previous()>=3 && s.previousEarly()*2>=s.previous());
        String focus=jungle ? "进河道前先看相邻两路能否支援，不能先到就保留撤退路线。" :
            "过河道前确认敌方打野位置，缺少视野时留好撤退技能。";
        if (farm && !safety) focus=jungle ? "抓人前先选好下一组野怪，没有机会就回到刷野路线。" :
            "支援前看下一波兵线的位置，回线后记录漏掉的补刀。";
        if (pair && !jungle) {
            add(scope,tools,candidates,"对线",ally.name()+"打"+enemy+(s.early()?"撤退":"六级"),
                List.of(ally.id(),s.opponent()),"对位处理",focus);
        }
        add(scope,tools,candidates,"打法",ally.name()+"打法",List.of(ally.id()),
            farm && !safety ? "发育节奏" : "进场与撤退",focus);
        if (s.enemyObjectives()>0 || s.windowDeaths()>0 || !safety)
            add(scope,tools,candidates,"团战",ally.name()+"团战",List.of(ally.id()),
                s.enemyObjectives()>0 ? "资源团准备" : "团战进场",
                s.enemyObjectives()>0 ? "下次争夺资源前，先确认队友到场人数和入口视野，再决定接团还是换资源。" :
                "下一次进场前先确认队友跟进距离，复盘时检查自己是否先于队友到场。");
        if (candidates.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (s.enemyObjectives()>0 && !safety && !farm && candidates.get(candidates.size()-1).source().kind().equals("团战"))
            Collections.rotate(candidates,1);
        String question=ally.name()+" "+s.role()+" 对位"+enemy+"，击杀/死亡/助攻 "+s.kills()+"/"+s.deaths()+"/"+s.assists()
            +"，前十分钟是否阵亡："+(s.early()?"是":"否")+"，此前"+s.previous()+"场中"+s.previousEarly()+"场前十分钟阵亡。"
            +"重点时段经济差下降"+s.drop()+"金，补刀差变化"+Objects.toString(s.csChange(),"未知")
            +"，阵亡"+s.windowDeaths()+"次，敌方拿下"+s.enemyObjectives()+"个资源。选择最有针对性的下局练习。";
        var options=candidates.stream().map(a->a.title()+"："+a.action()).toList();
        var chosen=new StringBuilder();
        boolean selected=options.size()>1 && model.answer(question,options,chosen::append);
        int index=selected ? options.indexOf(chosen.toString()) : -1;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Result(
            index<0 ? "规则复盘" : "本地 Qwen 选练习",Knowledge.PATCH,tools,candidates.get(Math.max(index,0))));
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

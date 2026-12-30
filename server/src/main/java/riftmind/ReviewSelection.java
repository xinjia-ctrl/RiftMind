package riftmind;

import riftmind.review.EventSink;

import java.io.*;
import java.util.*;
import riftmind.RiotHistory.Game;
import riftmind.ReviewAgent.*;

final class ReviewSelection {
    static final Map<String,String> ROLES=Map.of("TOP","上路","JUNGLE","打野","MIDDLE","中路",
        "BOTTOM","下路","UTILITY","辅助");

    record Sample(Query query,Catalog catalog,String question,List<Game> games,
                  Map<String,Integer> numbers,Map<String,String> names,List<String> facts,
                  String label,boolean losses,boolean needsTimeline) {}

    static String id(Game g) {
        return "FiddleSticks".equals(g.champion())?"Fiddlesticks":g.champion();
    }

    static boolean lossQuestion(String question) {
        return question.matches("(?s).*((?:为什么|为啥|怎么).{0,6}输(?!出|入)|输在哪|输的原因|输因|连败|败因|负局|输掉).*")
            && !question.matches("(?s).*(对比|比较|胜负差异|胜负区别).*");
    }

    static List<Game> focus(List<Game> games,boolean comparing) {
        if (comparing) {
            var win=games.stream().filter(Game::win).findFirst();
            var loss=games.stream().filter(g->!g.win()).findFirst();
            if (win.isPresent() && loss.isPresent()) return List.of(loss.get(),win.get());
        }
        return games.stream().sorted(Comparator.comparing(Game::win)).limit(2).toList();
    }

    static Optional<Sample> select(Query query,RiotHistory riot,CatalogStore store,EventSink out) throws IOException {
        var rows=riot.snapshot(query.snapshot());
        if (rows==null) { out.emit("error","战绩快照已过期，请重新查询。"); return Optional.empty(); }
        var catalog=store.current();
        String question=query.question().strip();
        var heroes=Knowledge.mentioned(catalog,Knowledge.normalize(question));
        if (heroes.size()>1) { out.emit("error","一次请只指定一个自己使用的英雄。"); return Optional.empty(); }
        var previous=query.previous();
        if (previous!=null && !previous.valid(rows.size())) {
            out.emit("error","练习关联已失效，未调用云端。"); return Optional.empty();
        }
        var games=new ArrayList<Game>();
        var numbers=new HashMap<String,Integer>();
        var evidence=new ArrayList<String>();
        var names=new HashMap<String,String>();
        for (int i=0;i<rows.size();i++) {
            if (previous!=null && previous.number()!=i+1) continue;
            var g=rows.get(i);
            if (g.mapId()!=11 || g.player()<1 || g.player()>10 || numbers.containsKey(g.id())
                    || (!heroes.isEmpty() && !heroes.contains(id(g)))) continue;
            String name=catalog.snapshot().heroes().stream().filter(h->h.id().equals(id(g)))
                .map(Catalog.Hero::name).findFirst().orElse(null);
            if (name==null) continue;
            games.add(g);
            names.put(g.id(),name);
            numbers.put(g.id(),i+1);
            evidence.add("第"+(i+1)+"场 "+name+" "+ROLES.getOrDefault(g.role(),"位置未知")+" 队列"+g.queue()
                +" "+(g.win()?"胜":"负")+" "+g.seconds()+"秒 击杀/阵亡/助攻 "+g.kills()+"/"+g.deaths()+"/"+g.assists()+" 补刀 "+g.cs());
        }
        if (games.isEmpty()) { out.emit("error","当前列表没有匹配的峡谷对局，未调用云端。"); return Optional.empty(); }
        if (previous!=null) {
            evidence.add("本页选择的练习方向：第"+previous.number()+"场 · "+previous.kind()+"，不视为已完成训练。");
            out.emit("step","关联本批第"+previous.number()+"场 · "+previous.kind());
        }
        var memory=query.memory();
        String label="";
        if (memory!=null) {
            if (!memory.valid() || games.stream().noneMatch(g->memory.champion().equals(id(g)) && memory.role().equals(g.role()))) {
                out.emit("error","历史摘要与选中对局不匹配，请调整选择，未调用云端。");
                return Optional.empty();
            }
            label=catalog.hero(memory.champion()).name()+" · "+ROLES.get(memory.role());
            evidence.add("本机历史（单独统计）"+label+" "+memory.games()+" 场，10 分钟前有阵亡 "+memory.early()+" 场，"
                +(memory.gap()==null?"没有对位经济数据":memory.compared()+" 场的 10 分钟平均对位经济差 "+memory.gap()+" 金"));
            if (memory.windows()!=null) evidence.add(label+" "+memory.windows().describe(memory.games()));
            out.emit("step","已召回 "+label+" 历史 "+memory.games()+" 场");
        }
        var planMemory=query.training();
        if (planMemory!=null) {
            if (!planMemory.valid() || games.stream().noneMatch(g->planMemory.champion().equals(id(g)) && planMemory.role().equals(g.role()))
                || memory!=null && (!memory.champion().equals(planMemory.champion()) || !memory.role().equals(planMemory.role()))) {
                out.emit("error","训练计划与所选英雄或位置不匹配，未调用云端。"); return Optional.empty();
            }
            String target=catalog.hero(planMemory.champion()).name()+" · "+ROLES.get(planMemory.role());
            evidence.add("本机训练计划 "+target+" "+planMemory.describe());
            out.emit("step","已附上 "+target+" 训练 "+planMemory.count()+"/3 场");
        }
        out.emit("step","战绩筛选 · "+games.size()+" 场，编号对应下方列表");
        var facts=List.copyOf(evidence);
        out.emit("facts",facts);
        boolean losses=lossQuestion(question);
        if (losses && games.stream().allMatch(Game::win)) {
            out.emit("error","所选样本没有负局，无法分析败因。请切换战绩范围。");
            return Optional.empty();
        }
        boolean needsTimeline=losses || previous!=null || GearReview.requested(question)
            || ReviewInvestigation.resources(question) || ReviewInvestigation.economy(question)
            || question.matches("(?s).*(时间线|首次阵亡).*");
        return Optional.of(new Sample(query,catalog,question,List.copyOf(games),Map.copyOf(numbers),
            Map.copyOf(names),facts,label,losses,needsTimeline));
    }
}

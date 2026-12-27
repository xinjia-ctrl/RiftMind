package riftmind;

import java.util.*;
import java.util.stream.Collectors;
import riftmind.RiotHistory.Game;
import riftmind.RiotHistory.Score;

record GearReview(String lineup,String inventory,String overlap,String pressure,String encounter,String purchases,String task) {
    static boolean requested(String question) {
        return List.of("出装","装备","阵容","护甲","魔抗").stream().anyMatch(question::contains);
    }

    private static String item(Catalog catalog,int id) {
        return catalog.snapshot().labels().getOrDefault(String.valueOf(id),"装备 #"+id);
    }

    private static String name(Catalog catalog,String id) {
        return catalog.snapshot().heroes().stream().filter(h->h.id().equals(id) ||
            ("FiddleSticks".equals(id) && h.id().equals("Fiddlesticks")))
            .map(Catalog.Hero::name).findFirst().orElse("未知英雄");
    }

    private static String team(Catalog catalog,Game game,int team) {
        return game.roster().entrySet().stream().filter(e->e.getValue().team()==team)
            .sorted(Map.Entry.comparingByKey()).map(e->name(catalog,e.getValue().champion()))
            .collect(Collectors.joining("、"));
    }

    static GearReview analyze(Catalog catalog,Game game,MatchReview review) {
        var me=game.roster().get(game.player());
        if (me==null || me.score()==null || (me.team()!=100 && me.team()!=200)) return null;
        int enemy=300-me.team();
        String allies=team(catalog,game,me.team()), foes=team(catalog,game,enemy);
        String lineup="我方 "+allies+" ｜ 敌方 "+(foes.isEmpty()?"未知":foes);
        Score score=me.score();
        var slots=score.items()==null?List.<Integer>of():score.items().stream().limit(6).toList();
        var held=slots.stream().filter(i->i!=null && i>0).toList();
        boolean missing=slots.size()<6 || slots.contains(null);
        String inventory=held.stream().map(i->item(catalog,i)).collect(Collectors.joining("、"));
        if (inventory.isEmpty()) inventory=missing?"数据缺失":"六格均为空";
        else if (missing) inventory+="（部分槽位缺失）";
        var build=catalog.hero(ReviewSelection.id(game)).build();
        String overlap="";
        if (build!=null && !held.isEmpty()) {
            var shared=build.items().stream().distinct().filter(held::contains)
                .map(i->item(catalog,i)).collect(Collectors.joining("、"));
            overlap=shared.isEmpty()?"已知装备与攻略示例没有重合":"与攻略重合 · "+shared;
        }
        String encounter="";
        if (review!=null && review.deaths().size()==game.deaths() && !review.deaths().isEmpty()) {
            int first=Collections.min(review.deaths());
            var participants=new LinkedHashSet<String>();
            for (var e:review.events()) {
                if (!"DEATH".equals(e.kind()) || e.seconds()!=first) continue;
                var ids=new LinkedHashSet<Integer>();
                ids.add(e.killer());
                ids.addAll(e.assists());
                for (int id:ids) {
                    var p=game.roster().get(id);
                    if (p!=null && p.team()==enemy) participants.add(name(catalog,p.champion()));
                }
            }
            if (!participants.isEmpty()) encounter=String.format(Locale.ROOT,"%d:%02d 首次阵亡，敌方参与英雄 · %s",
                first/60,first%60,String.join("、",participants));
        }
        String pressure="承伤明细不足";
        String check="先核对主要伤害类型，再决定防御装";
        var p=score.physicalTaken();
        var m=score.magicTaken();
        var t=score.trueTaken();
        if (p!=null && m!=null && t!=null && (long)p+m+t>0) {
            pressure="全场承伤 · 物理 "+p+" / 魔法 "+m+" / 真实 "+t;
            long total=(long)p+m+t;
            if (2L*p>total) check="物理承伤过半，回看是否需要提前补护甲";
            else if (2L*m>total) check="魔法承伤过半，回看是否需要提前补魔抗";
            else if (2L*t>total) check="真实承伤过半，优先检查能否避开伤害来源";
            else check="承伤类型较分散，先核对关键团战中谁对你威胁最大";
        }
        String purchases="";
        if (review!=null && review.trades()!=null) {
            var seen=new HashSet<Integer>();
            purchases=review.trades().stream().filter(r->"BUY".equals(r.kind()) && !r.undone()
                && held.contains(r.item()) && seen.add(r.item()))
                .map(r->String.format(Locale.ROOT,"%d:%02d %s",r.ms()/60000,r.ms()/1000%60,item(catalog,r.item())))
                .collect(Collectors.joining("、"));
            if (!purchases.isEmpty()) purchases="结算物品首次有效购买 · "+purchases;
        }
        return new GearReview(lineup,inventory,overlap,pressure,encounter,purchases,
            check+"。下局回城时记录一次选装理由，并与攻略示例对照。");
    }
}

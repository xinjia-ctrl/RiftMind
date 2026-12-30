package riftmind;

import riftmind.agent.ReviewTools;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Deterministic regression fixtures. No network, user records or model inference. */
final class ReviewEvaluation {
    record Check(String group,String name,boolean passed) {}
    private final List<Check> results=new ArrayList<>();
    private void check(String group,String name,BooleanSupplier test) {
        boolean passed;
        try { passed=test.getAsBoolean(); }
        catch (RuntimeException ex) { passed=false; }
        results.add(new Check(group,name,passed));
    }
    static List<Check> checks() {
        var suite=new ReviewEvaluation();
        suite.run();
        return List.copyOf(suite.results);
    }
    private void run() {
        var allowed=List.of("时间线","胜负对比");
        check("工具规划","保留顺序并去重",()->ReviewTools.parsePlan("{\"tools\":[\"时间线\",\"时间线\",\"英雄攻略\"]}")
            .equals(List.of("时间线","英雄攻略")));
        check("工具规划","拒绝未注册工具",()->ReviewTools.parsePlan("{\"tools\":[\"写入\"]}").isEmpty());
        check("工具规划","允许当前动作",()->ReviewTools.decision("{\"action\":\"时间线\"}",allowed).equals("时间线"));
        check("工具规划","拒绝提前结束",()->ReviewTools.decision("{\"action\":\"结束\"}",allowed).isEmpty());
        check("工具规划","拒绝附加参数",()->ReviewTools.decision("{\"action\":\"时间线\",\"id\":1}",allowed).isEmpty());
        check("练习选择","接受最后一项",()->ReviewTraining.choice("{\"choice\":3}",3)==3);
        check("练习选择","越界时回退",()->ReviewTraining.choice("{\"choice\":4}",3)==0);
        check("练习选择","文本编号回退",()->ReviewTraining.choice("{\"choice\":\"2\"}",3)==0);

        var game=new RiotHistory.Game("fixture",1,1500,420,"XinZhao","","JUNGLE",false,2,0,1,150,1,6,11,Map.of());
        var first=new MatchReview.Event(430,"DRAGON",1,100,List.of(),null,null);
        var second=new MatchReview.Event(810,"DRAGON",6,200,List.of(),null,null);
        var point=new MatchReview.Point(600,3450,65,60,-250,-4);
        var review=new MatchReview(List.of(),List.of(),List.of(first,second),List.of(point));
        check("单局追问","拆分兵线和野怪补刀",()->ReviewDialogue.resolve(game,review,"10分钟补刀",null)
            .facts().stream().anyMatch(f->f.contains("线上 5，野怪 60")));
        check("单局追问","缺少采样不推算",()->ReviewDialogue.resolve(game,review,"12分钟经济",null).anchor()==null);
        check("单局追问","多条小龙先澄清",()->ReviewDialogue.resolve(game,review,"小龙",null).choices().size()==2);
        check("单局追问","追问沿用第二条小龙",()->{
            var original=ReviewDialogue.resolve(game,review,"第二条小龙",null);
            var reply=ReviewDialogue.resolve(game,review,"如果当时不去呢？",original.anchor());
            return reply.title().contains("13:30") && reply.advice().contains("无法确定");
        });
    }
}

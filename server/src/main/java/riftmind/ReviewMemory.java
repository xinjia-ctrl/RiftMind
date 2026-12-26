package riftmind;

import java.util.Set;

/** Browser summaries are untrusted preferences, never additional observations of this match. */
public final class ReviewMemory {
    private ReviewMemory() {}
    private static boolean gold(Integer n) { return n!=null && n>=-100000 && n<=100000; }
    private static boolean three(int n) { return n>=0 && n<=3; }

    public record Windows(int recentEarly,int priorEarly,Integer recentGold,Integer priorGold,int multi) {
        boolean valid(int games,int early,int compared) {
            int rest=early-recentEarly-priorEarly;
            int complete=(recentGold==null?0:1)+(priorGold==null?0:1);
            return games>=6 && three(recentEarly) && three(priorEarly) && rest>=0 && rest<=games-6
                && multi>=0 && multi<=games && compared>=3*complete && compared<=games-(2-complete)
                && (recentGold==null || gold(recentGold)) && (priorGold==null || gold(priorGold));
        }
        String describe(int games) {
            return "历史子集（再前三场→最近三场）前10分钟有阵亡 "+priorEarly+"→"+recentEarly+" 场，"
                +(priorGold==null || recentGold==null?"经济采样不全，不做分组比较":
                    "10分钟平均对位经济差 "+priorGold+"→"+recentGold+" 金")
                +"。历史全部 "+games+" 场中 "+multi+" 场有多人参与击杀本人。";
        }
    }

    public record Training(String champion,String role,String metric,Integer baseline,Integer count,Integer after) {
        boolean inRange(int n) {
            return switch (metric) {
                case "safe","ready" -> three(n);
                case "kp" -> n>=0 && n<=100;
                case "cs" -> !"UTILITY".equals(role) && n>=-2000 && n<=2000;
                case "gold" -> !"UTILITY".equals(role) && gold(n);
                default -> false;
            };
        }
        boolean valid() {
            return champion!=null && role!=null && metric!=null && baseline!=null && count!=null && three(count)
                && (count==3)==(after!=null) && inRange(baseline) && (after==null || inRange(after));
        }
        String describe() {
            String unit=switch(metric) {case "gold" -> " 金"; case "cs" -> " 刀"; case "kp" -> "%"; default -> "/3 场";};
            String name=switch(metric) {
                case "ready" -> "资源被击杀前60秒零阵亡场次";
                case "kp" -> "场均参团率";
                case "cs" -> "10分钟平均对位补刀差";
                case "gold" -> "10分钟平均对位经济差";
                default -> "前10分钟零阵亡";
            };
            return name+"，训练前 "+baseline+unit+
                "，已记录 "+count+"/3 场，"+(after==null?"尚不比较":"训练后 "+after+unit)
                +"。可能与已有样本重叠，不合并统计，不推断训练因果。";
        }
        String checkpoint() {
            return switch(metric) {
                case "ready" -> "下局核对每次史诗野怪被击杀前 60 秒是否阵亡。";
                case "kp" -> "下局结束时核对参团率，回看一次没有跟上队友的时机。";
                case "cs" -> "下局记录 10 分钟对位补刀差，对照训练前均值 "+baseline+" 刀。";
                case "gold" -> "下局记录 10 分钟对位经济差，对照训练前均值 "+baseline+" 金。";
                default -> "下局结束后核对前 10 分钟是否零阵亡。";
            };
        }
    }

    public record Previous(int number,String kind) {
        String followUp() {
            return switch (kind) {
                case "团战" -> "进阶检查：对比两次进场，分别记录第一位能跟上的队友和进场目标。";
                case "出装" -> "进阶检查：在第一件大件完成时，记下另一件可选装备和放弃它的原因。";
                case "连招" -> "进阶检查：回看两次换血，标出第一次技能顺序发生变化的位置。";
                case "对线" -> "进阶检查：回看第一次主动换血，记录当时双方兵线与关键技能状态。";
                default -> "进阶检查：对照攻略，分别记录一次执行成功和一次没能执行的情形。";
            };
        }
        boolean valid(int size) {
            return number>=1 && number<=size && kind!=null && Set.of("打法","团战","对线","出装","连招").contains(kind);
        }
    }
}

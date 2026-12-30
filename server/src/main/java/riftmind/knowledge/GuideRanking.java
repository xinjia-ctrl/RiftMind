package riftmind.knowledge;

import java.util.*;

/** Score Chinese bigrams within the filtered candidate set. Keep intent separate from text relevance. */
public final class GuideRanking {
    private static final String KNOCKUP="(?:普攻|平a|普a).{0,10}(?:击飞|挑飞|打到空中|挑起)";
    private static final String ENGAGE="切入?后排|队友跟进|五人抱团|五打五|5v5";

    public static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9一-龥]","")
            .replace("3级","三级").replace("6级","六级").replace("ban","禁用")
            .replace("怎么出装备","出装").replace("怎么防抓","防抓").replace("打团","团战");
    }

    public static String impliedTool(String q) {
        if (q.matches(".*(装备|出装|买什么|出什么|符文|加点|技能点|神装|购物清单).*")) return "";
        if (q.matches(".*"+KNOCKUP+".*")) return "连招";
        return q.matches(".*(?:"+ENGAGE+").*") ? "团战" : "";
    }

    private record Match(Doc doc,int length,Map<String,Integer> frequency) {}

    public static List<String> lexical(List<Doc> corpus,String query) {
        var terms=new LinkedHashSet<String>();
        if (query.length()==1) terms.add(query);
        for (int i=1;i<query.length();i++) terms.add(query.substring(i-1,i+1));
        var counts=new HashMap<String,Integer>();
        var matches=new ArrayList<Match>();
        double total=0;
        for (var doc:corpus) {
            String title=normalize(doc.title()),body=normalize(doc.text());
            int length=title.length()+body.length();
            total+=length;
            var tf=new HashMap<String,Integer>();
            for (var term:terms) {
                int f=title.contains(term)?4:0;
                for (int i=body.indexOf(term);i>=0;i=body.indexOf(term,i+1)) f++;
                if (f>0) {
                    tf.put(term,f);
                    counts.merge(term,1,Integer::sum);
                }
            }
            if (!tf.isEmpty()) matches.add(new Match(doc,length,tf));
        }
        double mean=Math.max(1,total/corpus.size());
        var scores=new LinkedHashMap<String,Double>();
        for (var m:matches) {
            double score=0;
            for (var term:terms) {
                int f=m.frequency().getOrDefault(term,0);
                if (f==0) continue;
                int df=counts.get(term);
                double idf=Math.log1p((corpus.size()-df+0.5)/(df+0.5));
                score+=idf*f*2.2/(f+1.2*(0.25+0.75*m.length()/mean));
            }
            scores.put(m.doc().id(),score);
        }
        return scores.keySet().stream().sorted(Comparator.comparingDouble(scores::get).reversed()).limit(40).toList();
    }

    private static final Map<String,List<String>> HINTS=Map.of(
        "防抓",List.of("防打野","怎么躲","怎么防","绕后","来抓","避免被抓","防gank","防止被抓"),
        "团战",List.of("开团","五打五","5v5","大团","正面团"),
        "连招",List.of("接技能","技能顺序","技能衔接","技能怎么接"),
        "出装",List.of("买什么","买啥","装备","第一件","首件","神装","出什么"),
        "加点",List.of("主什么","副什么","点技能","技能加点","先升","技能升级","主升"),
        "符文",List.of("天赋","基石","副系","主系"),
        "反选",List.of("克制","拿谁打","谁打","谁能压制","选谁打","counter"),
        "禁用",List.of("怕谁","最难打","禁谁","禁掉"),
        "打法",List.of("怎么玩","思路","怎么操作"));
    private static final Map<String,List<String>> STAGES=Map.of(
        "开局",List.of("刚上线","一级","出门","开局"),
        "三级",List.of("三级","到三","升三","三个基础技能齐","三个小技能齐"),
        "六级",List.of("六级","有大招","到六","升六","有大了","解锁大招"),
        "撤退",List.of("撤退","该走","后撤","该退","撤离","别打","该收手","不能继续追","别追","停止追击"));
    public static int stageIndex(String query,String stage) {
        return STAGES.get(stage).stream().mapToInt(query::indexOf).filter(i->i>=0).min().orElse(-1);
    }

    public record Boost(String reason,double weight) {}
    public static Boost boost(Doc d,String q,boolean pair) {
        if (pair && d.kind().equals("对线")) {
            for (var stage:STAGES.entrySet())
                if (d.title().contains(" · "+stage.getKey()) && stage.getValue().stream().anyMatch(q::contains))
                    return new Boost("对线阶段 · "+stage.getKey(),0.10);
            return new Boost("指定对位",0.04);
        }
        if ((d.kind().equals("连招") || d.kind().equals("团战")) && d.kind().equals(impliedTool(q)))
            return new Boost("动作意图 · "+d.kind(),0.08);
        if (q.contains(d.kind()) || HINTS.getOrDefault(d.kind(),List.of()).stream().anyMatch(q::contains))
            return new Boost("问题类型 · "+d.kind(),0.05);
        return new Boost("",0);
    }
}

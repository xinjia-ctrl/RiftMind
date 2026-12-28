package riftmind;

import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import riftmind.Coach.Context;

/** 每轮只选择一种对话路径。独立比较先于普通对线解析，避免把比较对象当成敌我双方。 */
record CoachDialogue(Context context,CoachComparison comparison,boolean gank) {
    private static final Pattern GANK = Pattern.compile("防抓|来抓|抓我|打野|绕后|gank");

    static boolean gankQuestion(String q) { return GANK.matcher(q).find(); }

    static CoachDialogue parse(Catalog c,String q,Context previous) {
        return parse(c,q,previous,CoachSemantics.roles(q,Knowledge.mentions(c,q)),null);
    }

    static void validate(Catalog c,Context previous) {
        if (previous!=null) {
            if (previous.ally()!=null) c.hero(previous.ally());
            if (previous.enemy()!=null) c.hero(previous.enemy());
            if (previous.jungle()!=null) c.hero(previous.jungle());
            previous.pair().forEach(c::hero);
        }
    }

    static CoachDialogue parse(Catalog c,String q,Context previous,CoachSemantics.Roles roles,CoachSemantics parsed) {
        validate(c,previous);
        var ids=roles.ids();
        if (ids.size()==3) {
            if (parsed==null) parsed=CoachSemantics.local(c,q,roles);
            if (parsed==null || !parsed.valid(c,roles,q)) return null;
            if (parsed.intent()==CoachSemantics.Intent.MATCHUP_COMPARISON) {
                var comparison=new CoachComparison("对线难度",parsed.ally(),parsed.opponents());
                return new CoachDialogue(comparison.context(),comparison,false);
            }
            return new CoachDialogue(new Context(parsed.ally(),parsed.enemy(),parsed.enemyJungler()),null,true);
        }
        var comparison=CoachComparison.parse(q,previous,ids);
        if (comparison!=null) return new CoachDialogue(comparison.context(),comparison,false);
        boolean gank=gankQuestion(q) || (ids.size()==1 && roles.self()==null && roles.opponent()==null
            && c.hero(ids.get(0)).roles().contains("2") && (q.contains("避免被抓") || q.contains("怎么躲")));
        return new CoachDialogue(resolve(c,q,previous,new ArrayList<>(ids),gank,roles),null,gank);
    }

    static boolean enemyPick(String q) {
        return q.matches(".*(对面|对方|敌方|对手)(上单)?(先|已经)?(选|锁|拿|掏|pick).*");
    }

    static boolean opponentChange(String q) {
        return q.matches(".*(对面|对方|敌方|对手)(上单)?(换成|换了|换做|换作|改选|改成|改玩|改拿).*")
            || q.matches("^(那|如果|假如|要是)*(换成|换做|换作).*");
    }

    static boolean counterRequest(String q) {
        return q.matches(".*(谁克制|谁能压制|谁好打|反选|我(该|能)?(拿|选)(谁|啥|什么)|用谁打|选一个|优先选|选谁).*");
    }

    private static Context resolve(Catalog c,String q,Context previous,List<String> ids,boolean gank,CoachSemantics.Roles roles) {
        String a = previous == null ? null : previous.ally();
        String b = previous == null ? null : previous.enemy();
        String j = previous == null ? null : previous.jungle();
        if (ids.size()>3) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        boolean jungleOnly = false;
        if (gank && !ids.isEmpty()) {
            String candidate=roles.jungle();
            if (candidate==null && ids.size()==1 && roles.self()==null && roles.opponent()==null)
                candidate=ids.get(0);
            if (candidate!=null && c.hero(candidate).roles().contains("2")) {
                j=candidate;
                ids.remove(candidate);
                jungleOnly=ids.isEmpty();
            }
        }
        if (!gank && ids.size()==1 && a==null && CoachQuery.explaining(q) && q.indexOf("怕")>=0
                && Knowledge.mentioned(c,q.substring(0,q.indexOf("怕"))).isEmpty())
            return new Context(null,ids.get(0),null);
        if (ids.size()>2) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请注明敌方打野");
        if (ids.size()==2) {
            boolean enemyFirst = roles.self()!=null ? roles.self().equals(ids.get(1))
                : ids.get(0).equals(roles.opponent()) || q.matches("^(对面|对方|敌方|对手).*我.*");
            a = ids.get(enemyFirst ? 1 : 0);
            b = ids.get(enemyFirst ? 0 : 1);
            if (!gank) j = null;
        } else if (ids.size()==1) {
            String h = ids.get(0);
            if (!gank && opponentChange(q) && !h.equals(a))
                return new Context(a,h,h.equals(j)?null:j);
            if (!gank && !CoachQuery.listing(q) && !CoachQuery.explaining(q) && (enemyPick(q) || counterRequest(q))) {
                return new Context(h.equals(a) ? null : a,h,null);
            }
            if (!gank && a==null && b!=null && q.matches("^我(玩|选|拿|用).*") && !h.equals(b))
                return new Context(h,b,j);
            if (a!=null && !h.equals(a) && (CoachQuery.explaining(q) || q.startsWith("对面") || q.startsWith("对手") || q.startsWith("换成"))) {
                b = h;
            } else if (!h.equals(a) || q.contains("克制") || (CoachQuery.listing(q) && !CoachQuery.explaining(q))) {
                a = h;
                b = null;
                if (!gank) j = null;
            }
        } else if (!jungleOnly && (q.contains("换边") || q.contains("反过来")) && b != null) {
            String tmp = a; a = b; b = tmp; j = null;
        }
        if (j!=null && (j.equals(a) || j.equals(b))) j=null;
        return new Context(a,b,j);
    }

}

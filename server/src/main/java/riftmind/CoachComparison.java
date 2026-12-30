package riftmind;

import riftmind.knowledge.Doc;

import java.util.*;

/** 比较对象不占用敌我位置。仅对线难度需要第三位英雄作为视角。 */
record CoachComparison(String dimension, String perspective, List<String> pair) {
    private static final List<String> DIMENSIONS=List.of("团战","出装","符文","加点","连招","打法");

    static boolean difficulty(String q) {
        return q.matches(".*(难打|难对付|难处理|更怕|更难受|更克制|更值得禁|更该禁|更不好打).*");
    }

    static CoachComparison parse(String q,Coach.Context previous,List<String> ids) {
        if (previous!=null && previous.awaitingAlly() && previous.pair().size()==2 && ids.size()==1
                && !previous.pair().contains(ids.get(0)) && !q.matches(".*(怕谁|出装|团战|符文|对面|怎么玩).*"))
            return new CoachComparison("对线难度",ids.get(0),previous.pair());
        String kind=DIMENSIONS.stream().filter(q::contains).findFirst().orElse(null);
        if (q.matches(".*(开团|接团|团控|团更|团厉害).*")) kind="团战";
        boolean difficulty=difficulty(q);
        boolean follow=ids.isEmpty() && previous!=null && previous.pair().size()==2
            && (kind!=null || difficulty || CoachQuery.comparing(q));
        if (q.matches(".*(打野|来抓|防抓).*") && kind==null) return null;
        if (!follow && (ids.size()<2 || ids.size()>2 || !(CoachQuery.comparing(q)
                || q.matches(".*(哪个|谁|哪一个).*(更|厉害|适合|强|难打|好用).*")
                || (kind!=null && q.matches(".*(区别|差别|各自|分别).*"))))) return null;
        var pair=follow?previous.pair():ids;
        if (difficulty) {
            String ally=previous==null?null:previous.ally();
            if (ally!=null && pair.contains(ally)) ally=null;
            return new CoachComparison("对线难度",ally,pair);
        }
        return new CoachComparison(kind==null?"待确认":kind,null,pair);
    }

    CoachComparison refine(String q,CoachModel model,CoachMetrics.Run run) {
        run.planner="结构化对比";
        if (!dimension.equals("待确认") || model==null || !model.enabled()) return this;
        long start=System.nanoTime();
        var options=DIMENSIONS.stream().map(d->"对比·"+d).toList();
        run.planner="DeepSeek 未采纳 · 规则兜底";
        try {
            var labels=model.plan("仅识别两位英雄的比较维度，问题="+q,options);
            if (labels.size()!=1 || !options.contains(labels.get(0))) return this;
            run.planner="DeepSeek + 对比校验";
            return new CoachComparison(labels.get(0).substring("对比·".length()),null,pair);
        } catch (java.io.IOException unavailable) {
            return this;
        } finally {
            run.planMs=CoachMetrics.elapsed(start);
        }
    }

    Coach.Context context() { return new Coach.Context(perspective,null,null,pair,dimension.equals("对线难度") && perspective==null); }

    String clarification() {
        if (dimension.equals("待确认")) return "想比较团战、打法、出装、连招，还是对线难度？";
        if (dimension.equals("对线难度") && perspective==null) return "我方玩哪位英雄？直接回复英雄名就可以。";
        return null;
    }

    record Lookup(String label,String tool,String query,List<String> heroes) {}
    List<Lookup> lookups(Catalog c) {
        return pair.stream().map(id->{
            String name=c.hero(id).name();
            if (perspective==null) return new Lookup(name,dimension,name+" "+dimension,List.of(id));
            String ally=c.hero(perspective).name();
            boolean hasBan=c.hero(perspective).bans().stream().anyMatch(b->b.target().equals(id));
            if (!hasBan && !c.matches(perspective,id).isEmpty())
                return new Lookup(name,"对线",ally+"打"+name+" 撤退信号",List.of(perspective,id));
            return new Lookup(name,"禁用",ally+"为什么怕"+name,List.of(perspective,id));
        }).toList();
    }

    record Result(List<Doc> docs,String answer,String retrieval) {}
    Result retrieve(Catalog c,CoachTools scope,CoachMetrics.Run run) {
        var docs=new ArrayList<Doc>();
        var missing=new ArrayList<String>();
        var lines=new ArrayList<String>();
        var hints=new ArrayList<String>();
        String mode="keyword";
        for (var lookup:lookups(c)) {
            long start=System.nanoTime();
            var found=scope.lookup(lookup.tool(),lookup.query(),lookup.heroes());
            if (found.mode().equals("hybrid")) mode="hybrid";
            var doc=found.hits().stream()
                .filter(d->!lookup.tool().equals("对线") || d.id().endsWith("/3")).findFirst();
            run.steps.add(new CoachMetrics.Step(dimension,CoachMetrics.elapsed(start),found.mode(),
                doc.isPresent()?1:0,0,"对比依据"));
            if (doc.isEmpty()) { missing.add(lookup.label()); continue; }
            var d=doc.get();
            docs.add(d);
            String ref="["+docs.size()+"]";
            String detail=d.text().split(" 应对：",2)[0];
            lines.add(lookup.label()+ref+(d.kind().equals("对线")?" · 撤退信号：":"：")+detail);
            String hint=condition(detail);
            if (!hint.isEmpty()) hints.add(hint+(perspective==null?"选":"更要防")+lookup.label()+ref);
        }
        String lead;
        if (!missing.isEmpty()) lead="缺少"+String.join("、",missing)+"的"+dimension+"攻略，暂时无法完整比较。";
        else if (dimension.equals("出装") || dimension.equals("加点")) {
            var left=sequence(docs.get(0));
            var right=sequence(docs.get(1));
            int i=0;
            while (i<Math.min(left.length,right.length) && left[i].equals(right[i])) i++;
            lead=i<Math.min(left.length,right.length)
                ? "第"+(i+1)+"步开始不同，"+c.hero(pair.get(0)).name()+"选"+left[i]+"[1]，"
                    +c.hero(pair.get(1)).name()+"选"+right[i]+"[2]。"
                : "两份建议在共同列出的步骤中一致[1][2]。";
        }
        else if (hints.size()==2 && perspective!=null)
            lead=c.hero(perspective).name()+"对线时，"+String.join("，",hints)+"。";
        else if (hints.size()==2) lead=String.join("，",hints)+"。";
        else lead=perspective==null?"两位英雄的"+dimension+"差异如下。":"已有攻略说明了各自的威胁，无法据此排出绝对难度。";
        return new Result(List.copyOf(docs),lead+"\n\n"+String.join("\n",lines),mode);
    }

    private static String[] sequence(Doc doc) {
        return doc.text().split("。",2)[0].split(" → ");
    }

    // 条件必须能从命中的攻略中找到，不能根据英雄名推断胜率或强弱。
    private String condition(String text) {
        if (dimension.equals("团战")) {
            if (text.contains("切断") && text.contains("路口")) return "狭窄路口需要分割阵型时";
            if (text.contains("控制") && text.contains("保护")) return "队伍缺控制或需要保护队友时";
        }
        if (perspective!=null) {
            if (text.contains("最大生命值") && text.contains("反复")) return "担心持续换血被按最大生命值消耗时";
            if (text.contains("击飞") && text.contains("多段")) return "担心被多段击飞打断时";
        }
        return "";
    }
}

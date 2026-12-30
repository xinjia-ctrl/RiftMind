package riftmind;

import riftmind.knowledge.Doc;
import riftmind.knowledge.GuideRanking;
import riftmind.knowledge.RetrievalChannels;
import riftmind.knowledge.RetrievalPipeline;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;
import static java.nio.charset.StandardCharsets.UTF_8;

public class RerankEvaluation {
    private static final JsonMapper JSON=JsonMapper.builder().build();

    static int position(RetrievalPipeline.Result result,String target) {
        int rank=0;
        for (var d:result.hits()) {
            rank++;
            if (target.endsWith("/")?d.id().startsWith(target):d.id().equals(target)) return rank;
        }
        return 0;
    }

    private static int channelRank(List<String> ids,String target) {
        for(int i=0;i<ids.size();i++) {
            if (target.endsWith("/") ? ids.get(i).startsWith(target) : ids.get(i).equals(target)) return i+1;
        }
        return 0;
    }

    private static void capture(Map<String,Object> row,String mode,RetrievalPipeline.Result result,String target) {
        row.put(mode,position(result,target));
        row.put(mode+"_hits",result.hits().stream().map(Doc::id).toList());
    }

    static void report(String mode,List<Integer> ranks) {
        double mrr=ranks.stream().mapToDouble(r->r==0?0:1.0/r).average().orElseThrow();
        System.out.printf(Locale.ROOT,"%s n=%d Top1=%d Top3=%d MRR@6=%.4f%n",mode,ranks.size(),
            Collections.frequency(ranks,1),ranks.stream().filter(r->r>0 && r<=3).count(),mrr);
    }


    private static String intent(String target) {
        if (target.contains("/vs/")) return "对线";
        if (target.contains("/ban/")) return "禁用";
        if (target.contains("/pick/")) return "反选";
        return target.substring(target.lastIndexOf('/')+1);
    }

    private static void reportByIntent(String label,List<String> intents,List<Integer> ranks) {
        var grouped=new TreeMap<String,List<Integer>>();
        for (int i=0;i<ranks.size();i++)
            grouped.computeIfAbsent(intents.get(i),key->new ArrayList<>()).add(ranks.get(i));
        for (var entry:grouped.entrySet())
            report(label+" / "+entry.getKey(),entry.getValue());
    }

    private static double[] vector(String text,BufferedWriter writer,BufferedReader reader) throws Exception {
        writer.write(JSON.writeValueAsString(text));
        writer.newLine();
        writer.flush();
        var vector=JSON.readValue(reader.readLine(),double[].class);
        if (vector.length!=512) throw new AssertionError("向量维度错误");
        return vector;
    }

    private static double dot(double[] a,double[] b) {
        double sum=0;
        for (int i=0;i<a.length;i++) sum+=a[i]*b[i];
        return sum;
    }

    public static void main(String[] args) throws Exception {
        var env=new MockEnvironment();
        var process=new ProcessBuilder(args[0],"../knowledge/embed.py",args[1],"--stdio")
            .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (var store=new CatalogStore(env); var vectors=new VectorIndex(env);
             var kb=new Knowledge(store,new BattleCards(store),vectors);
             var writer=process.outputWriter(UTF_8); var reader=process.inputReader(UTF_8)) {
            var c=store.current();
            var all=kb.docs(c);
            var times=new ArrayList<Long>();
            var observations=new ArrayList<Map<String,Object>>();
            var bge=new GuideReranker((query,documents)->{
                try {
                    long start=System.nanoTime();
                    writer.write(JSON.writeValueAsString(Map.of("query",query,"documents",documents)));
                    writer.newLine();
                    writer.flush();
                    var line=reader.readLine();
                    if (line==null || JSON.readTree(line).path("results").size()!=documents.size())
                        throw new AssertionError("模型未返回全部候选分数");
                    var seen=new HashSet<Integer>();
                    for (var score:JSON.readTree(line).path("results")) {
                        var index=score.path("index");
                        var weight=score.path("relevance_score");
                        if(!index.isIntegralNumber() || !index.canConvertToInt() || index.asInt()<0
                                || index.asInt()>=documents.size() || !seen.add(index.asInt())
                                || !weight.isNumber() || !Double.isFinite(weight.asDouble()))
                            throw new AssertionError("Invalid model ranking");
                    }
                    times.add((System.nanoTime()-start)/1000000);
                    return line;
                } catch (Exception e) { throw new AssertionError(e); }
            });
            var vectorsByText=new HashMap<String,double[]>();
            for (boolean hybrid:List.of(false,true)) for (String set:List.of("cases","paraphrases")) {
                String label=(hybrid?"hybrid ":"lexical ")+set;
                var before=new ArrayList<Integer>();
                var after=new ArrayList<Integer>();
                var intents=new ArrayList<String>();
                for (String row:Files.readAllLines(Path.of("../knowledge/"+set+".tsv"))) {
                    var pair=row.split("\t");
                    var q=Knowledge.normalize(pair[0]);
                    var ids=Knowledge.mentioned(c,q);
                    var docs=all.stream().filter(d->ids.isEmpty() || ids.get(0).equals(d.hero()))
                        .filter(d->ids.size()<2 || ids.get(1).equals(d.other())).toList();
                    List<String> semantic=List.of();
                    if (hybrid) {
                        var question=vector("为这个句子生成表示以用于检索相关文章："+pair[0],writer,reader);
                        var scores=new HashMap<String,Double>();
                        for (var d:docs) {
                            if (!vectorsByText.containsKey(d.content()))
                                vectorsByText.put(d.content(),vector(d.content(),writer,reader));
                            scores.put(d.id(),dot(question,vectorsByText.get(d.content())));
                        }
                        semantic=scores.keySet().stream().sorted(Comparator.<String>comparingDouble(scores::get)
                            .reversed().thenComparing(Comparator.naturalOrder())).limit(40).toList();
                    }
                    var ranks=new RetrievalChannels.Rankings(GuideRanking.lexical(docs,q),semantic);
                    var plain=RetrievalPipeline.process(docs,ranks,q,ids.size());
                    var rules=RetrievalPipeline.process(docs,ranks,q,ids.size(),GuideReranker.local(null));
                    int calls=times.size();
                    var model=RetrievalPipeline.process(docs,ranks,q,ids.size(),bge);
                    if (plain.hits().size()>1 && calls==times.size()) throw new AssertionError("BGE skipped");
                    var observation=new LinkedHashMap<String,Object>();
                    observation.put("dataset",set);
                    observation.put("channel",hybrid?"hybrid":"lexical");
                    observation.put("question",pair[0]);
                    observation.put("target",pair[1]);
                    observation.put("in_scope",channelRank(docs.stream().map(Doc::id).toList(),pair[1])>0);
                    observation.put("keyword_rank",channelRank(ranks.keyword(),pair[1]));
                    observation.put("vector_rank",channelRank(semantic,pair[1]));
                    observation.put("model_called",calls!=times.size());
                    capture(observation,"plain",plain,pair[1]);
                    capture(observation,"rules",rules,pair[1]);
                    capture(observation,"bge",model,pair[1]);
                    observations.add(observation);
                    int a=position(rules,pair[1]), b=position(model,pair[1]);
                    if (a!=b) System.out.println(pair[0]+" "+a+" -> "+b);
                    before.add(a); after.add(b);
                    intents.add(intent(pair[1]));
                }
                report(label+" rules",before);
                report(label+" BGE",after);
                reportByIntent(label+" rules",intents,before);
                reportByIntent(label+" BGE",intents,after);
            }
            Collections.sort(times);
            if (times.isEmpty()) throw new AssertionError("未调用重排序模型");
            if(args.length>2) Files.writeString(Path.of(args[2]),JSON.writeValueAsString(Map.of(
                "rows",observations,"rerank_ms",times)),UTF_8);
            System.out.println("模型调用 "+times.size()+" 次，含冷启动 P95 "+times.get((int)Math.ceil(times.size()*.95)-1)+" ms");
        } finally { process.destroy(); }
    }
}

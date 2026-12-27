package riftmind;

import java.util.*;
import java.util.stream.Collectors;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import riftmind.Catalog.*;

@Service
public class Knowledge implements AutoCloseable {
    static final String PATCH = "16.24.1";
    public record Doc(String id, String kind, String hero, String other, String title, String text) {
        String content() { return title + " " + text; }
    }
    public record Rank(Integer keyword,Integer vector,String reason) {}
    public record Result(String patch,String mode,int total,List<Doc> hits,Map<String,Rank> ranks) {}
    private final CatalogStore store;
    private final BattleCards cards;
    private final VectorIndex vectors;
    private final RetrievalChannels channels;

    public Knowledge(CatalogStore store, BattleCards cards, VectorIndex vectors) {
        this.store = store;
        this.cards = cards;
        this.vectors = vectors;
        this.channels = new RetrievalChannels(vectors);
    }

    @Override @jakarta.annotation.PreDestroy
    public void close() { channels.close(); }

    @EventListener(ApplicationReadyEvent.class)
    public void warm() {
        if (vectors.enabled()) vectors.prepare(docs(store.current()));
    }

    private static String name(Hero h) { return h.name() + "（" + h.title() + "）"; }
    private static void add(List<Doc> docs, Hero h, String kind, String text) {
        docs.add(new Doc(h.id()+"/"+kind,kind,h.id(),null,name(h)+" · "+kind,text));
    }
    List<Doc> docs(Catalog c) {
        var docs = new ArrayList<Doc>();
        for (Hero h : c.snapshot().heroes()) {
            List<String> g = h.guide();
            if (g.size() == 6) {
                add(docs,h,"打法",g.get(0)+"。"+g.get(1)+" 常见失误："+g.get(5));
                add(docs,h,"连招",g.get(2)+"。"+g.get(3));
                add(docs,h,"团战",g.get(4));
            }
            Build b = h.build();
            if (b != null) {
                String items = b.items().stream().map(i -> c.snapshot().labels().getOrDefault(i.toString(),i.toString()))
                    .collect(Collectors.joining(" → "));
                add(docs,h,"出装",items+"。"+b.gearNote());
                add(docs,h,"符文",b.rune()+" · "+b.secondary()+"。"+b.runeNote());
                add(docs,h,"加点",String.join(" → ",b.levels()));
            }
            for (Ban x : h.bans()) docs.add(new Doc(h.id()+"/ban/"+x.target(),"禁用",h.id(),x.target(),
                h.name()+"怕谁 · 建议禁用"+name(c.hero(x.target())),x.why()+" 应对："+x.reply()));
            for (Pick x : h.picks()) docs.add(new Doc(h.id()+"/pick/"+x.ours(),"反选",h.id(),x.ours(),
                "谁克制"+h.name()+" · 反选"+name(c.hero(x.ours())),x.plan()+" 风险："+x.risk()));
            if (cards.gank(h.id()) != null) add(docs,h,"防抓",cards.gank(h.id()));
        }
        List<String> stages = List.of("开局","三级后","六级后","撤退信号");
        for (Match m : c.snapshot().matches()) {
            for (int i=0; i<m.steps().size(); i++) {
                docs.add(new Doc(m.ally()+"/vs/"+m.enemy()+"/"+i,"对线",m.ally(),m.enemy(),
                    c.hero(m.ally()).name()+"打"+c.hero(m.enemy()).name()+" · "+stages.get(i)+" · "+m.title(),m.steps().get(i)));
            }
        }
        return List.copyOf(docs);
    }

    static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9一-龥]","")
            .replace("3级","三级").replace("6级","六级").replace("ban","禁用")
            .replace("怎么出装备","出装").replace("怎么防抓","防抓").replace("打团","团战");
    }

    // 优先识别长别名，避免“蔚”等短名字拆散其他英雄名。
    static List<String> mentioned(Catalog c, String query) {
        return mentions(c,query).stream().map(Mention::id).distinct().toList();
    }

    record Mention(String id,int start,int end) {}
    static List<Mention> mentions(Catalog c,String query) {
        record Alias(String key, String id) {}
        List<Alias> aliases = new ArrayList<>();
        for (Hero h : c.snapshot().heroes()) {
            List<String> names = new ArrayList<>(h.aliases());
            names.addAll(List.of(h.name(),h.title(),h.id()));
            for (String s : names) if (!s.isBlank()) aliases.add(new Alias(normalize(s),h.id()));
        }
        aliases.sort(Comparator.comparingInt((Alias a) -> a.key.length()).reversed());
        var ids = new ArrayList<Mention>();
        for (int i=0; i<query.length(); i++) {
            for (Alias a : aliases) {
                if (!a.key.isEmpty() && query.startsWith(a.key,i)) {
                    ids.add(new Mention(a.id,i,i+a.key.length()));
                    i += a.key.length()-1;
                    break;
                }
            }
        }
        return List.copyOf(ids);
    }

    private static Integer position(List<String> ids,String id) {
        int index=ids.indexOf(id);
        return index<0?null:index+1;
    }

    static void fuse(Map<String,Double> scores, List<String> ranking) {
        for (int i=0;i<ranking.size();i++) scores.merge(ranking.get(i),1.0/(60+i+1),Double::sum);
    }

    public Result search(String query,String patch,String kind,boolean keywordOnly) {
        if (query.length()>120 || normalize(query).isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请输入 1 至 120 字的检索内容");
        if (!PATCH.equals(patch)) return new Result(patch,"unavailable",0,List.of(),Map.of());
        Catalog c = store.current();
        return retrieve(c,query,kind,mentioned(c,normalize(query)),keywordOnly);
    }

    Result retrieve(Catalog c,String query,String kind,List<String> names) {
        return retrieve(c,query,kind,names,false);
    }

    private Result retrieve(Catalog c,String query,String kind,List<String> names,boolean keywordOnly) {
        var all = docs(c);
        String q = normalize(query);
        var corpus = all.stream().filter(d -> kind.isBlank() || d.kind().equals(kind))
            .filter(d -> names.isEmpty() || names.get(0).equals(d.hero()))
            .filter(d -> names.size()<2 || names.get(1).equals(d.other())).toList();
        if (corpus.isEmpty()) return new Result(PATCH,"empty",all.size(),List.of(),Map.of());
        var request=new RetrievalChannels.Request(all,corpus,query,q);
        var rankings=channels.rank(request,keywordOnly || !vectors.enabled());
        var lexical=rankings.keyword();
        var semantic=rankings.vector();
        var scores=new HashMap<String,Double>();
        fuse(scores,lexical);
        fuse(scores,semantic);
        var reasons=new HashMap<String,String>();
        for (Doc d:corpus) {
            var boost=GuideRanking.boost(d,q,names.size()>=2);
            if (boost.weight()==0) continue;
            reasons.put(d.id(),boost.reason());
            scores.merge(d.id(),boost.weight(),Double::sum);
        }
        var hits=corpus.stream().filter(d->scores.containsKey(d.id()) || !names.isEmpty())
            .sorted(Comparator.comparingDouble((Doc d)->scores.getOrDefault(d.id(),0.0)).reversed())
            .limit(6).toList();
        var ranks=new LinkedHashMap<String,Rank>();
        for (var hit:hits) {
            String id=hit.id();
            ranks.put(id,new Rank(position(lexical,id),position(semantic,id),
                reasons.getOrDefault(id,scores.containsKey(id)?"":"英雄筛选")));
        }
        String mode=keywordOnly?"keyword":semantic.isEmpty()?vectors.mode():"hybrid";
        return new Result(PATCH,mode,all.size(),hits,ranks);
    }
}

package riftmind;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import riftmind.RiotClient.Failure;

@Service
public class RiotHistory {
    public record Query(String riotId, int queue) {}
    public record Game(String id, long started, int seconds, int queue, String champion,
                       String opponent, String role, boolean win, int kills, int deaths, int assists, int cs, int player, int rival,
                       int mapId, Map<Integer,Pick> roster, String gamePatch) {
        public Game(String id,long started,int seconds,int queue,String champion,String opponent,String role,
                    boolean win,int kills,int deaths,int assists,int cs,int player,int rival,int mapId,Map<Integer,Pick> roster) {
            this(id,started,seconds,queue,champion,opponent,role,win,kills,deaths,assists,cs,player,rival,mapId,roster,null);
        }
    }
    static String gamePatch(String version) {
        if (!version.matches("[0-9]{1,3}[.][0-9]{1,3}([.][0-9]{1,10}){0,3}")) return null;
        var parts=version.split("[.]");
        return parts[0]+"."+parts[1];
    }
    public record Score(String role,Integer kills,Integer deaths,Integer assists,Integer cs,
                        Integer gold,Integer damage,List<Integer> items,
                        Integer physicalTaken,Integer magicTaken,Integer trueTaken) {}
    public record Pick(String champion,int team,Score score) {
        public Pick(String champion,int team) { this(champion,team,null); }
    }

    private static Integer stat(tools.jackson.databind.JsonNode p,String key) {
        var value=p.path(key);
        return value.isIntegralNumber() && value.asLong()>=0 && value.asLong()<=Integer.MAX_VALUE
            ? value.asInt() : null;
    }

    private static Score score(tools.jackson.databind.JsonNode p) {
        Integer minions=stat(p,"totalMinionsKilled"), monsters=stat(p,"neutralMinionsKilled");
        var items=new ArrayList<Integer>(7);
        for (int i=0;i<7;i++) items.add(stat(p,"item"+i));
        return new Score(p.path("teamPosition").asString(""),stat(p,"kills"),stat(p,"deaths"),
            stat(p,"assists"),minions==null || monsters==null ? null : minions+monsters,
            stat(p,"goldEarned"),stat(p,"totalDamageDealtToChampions"),items,
            stat(p,"physicalDamageTaken"),stat(p,"magicDamageTaken"),stat(p,"trueDamageTaken"));
    }
    public record ReviewQuery(String id,int player,int rival) {}
    public record Feed(List<Game> games,int skipped,String snapshot) {}
    private static final String MATCH="/lol/match/v5/matches/";
    private final RiotClient client;
    private final ReviewRedis shared;
    private record PlayerMatch(String puuid,String match) {}

    // A miss serializes loads for this cache only. Hits never wait on network I/O.
    private static final class Recent<K,V> {
        private final Map<K,V> values=Collections.synchronizedMap(new LinkedHashMap<>(32,.75f,true) {
            @Override protected boolean removeEldestEntry(Map.Entry<K,V> entry) { return size()>100; }
        });
        V load(K key,Supplier<V> read) {
            V cached=values.get(key);
            if (cached!=null) return cached;
            synchronized(this) {
                cached=values.get(key);
                if (cached!=null) return cached;
                V fresh=read.get();
                if (fresh!=null) values.put(key,fresh);
                return fresh;
            }
        }
    }

    private final Recent<PlayerMatch,Game> gamesByPlayer=new Recent<>();
    private final Recent<ReviewQuery,MatchReview> timelines=new Recent<>();
    private final Recent<String,List<Game>> snapshots=new Recent<>();

    @Autowired
    RiotHistory(RiotClient client,Optional<ReviewRedis> redis) {
        this.client=client;
        shared=redis.orElse(null);
    }
    RiotHistory(RiotClient.Transport transport) { this(new RiotClient(transport),Optional.empty()); }

    List<Game> snapshot(String key) {
        return shared==null?snapshots.values.get(key):shared.lookup(key);
    }
    private static String segment(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+","%20");
    }

    public Feed history(Query query) {
        client.requireKey();
        String[] id = Objects.toString(query.riotId(),"").strip().split("#",-1);
        if (id.length!=2 || Arrays.stream(id).anyMatch(s -> s.isBlank() || s.length()>64 ||
            s.strip().matches("\\.{1,2}") || s.chars().anyMatch(Character::isISOControl)) ||
            !Set.of(0,420,440).contains(query.queue()))
            throw new Failure(400,"请输入游戏名#标签，并选择有效队列。");
        String puuid=client.read("/riot/account/v1/accounts/by-riot-id/"+segment(id[0].strip())+"/"+segment(id[1].strip()))
            .path("puuid").asString("");
        if (!puuid.matches("[A-Za-z0-9_-]+")) throw new Failure(502,"Riot 返回了无效的战绩数据。");
        var ids=client.read(MATCH+"by-puuid/"+puuid+"/ids?start=0&count=5"+
            (query.queue()==0 ? "" : "&queue="+query.queue()));
        if (!ids.isArray()) throw new Failure(502,"Riot 返回了无效的战绩数据。");
        List<Game> games=new ArrayList<>();
        int skipped=0;
        for (var item : ids) {
            String match=item.asString("");
            if (!match.matches("JP1_[0-9]+")) continue;
            if (games.size()+skipped>=5) break;
            try {
                var key=new PlayerMatch(puuid,match);
                var game=gamesByPlayer.load(key,()->parse(match,puuid,client.read(MATCH+match).path("info")));
                if (game==null) skipped++; else games.add(game);
            } catch (Failure e) {
                if (e.status!=404) throw e;
                skipped++;
            }
        }
        String snapshot=UUID.randomUUID().toString();
        if (shared!=null) shared.cache(snapshot,games);
        else snapshots.values.put(snapshot,List.copyOf(games));
        return new Feed(List.copyOf(games),skipped,snapshot);
    }

    public MatchReview review(ReviewQuery q) {
        client.requireKey();
        if (q.id()==null || !q.id().matches("JP1_[0-9]{1,20}") || q.player()<1 || q.player()>10 ||
            q.rival()<0 || q.rival()>10 || q.rival()==q.player())
            throw new Failure(400,"无效的对局或参与者编号。");
        return timelines.load(q,()->{
            var frames=client.read(MATCH+q.id()+"/timeline").path("info").path("frames");
            var review=MatchReview.from(frames,q.player(),q.rival());
            if (review==null) throw new Failure(404,"缺少该玩家的时间线数据。");
            return review;
        });
    }

    private static Game parse(String id,String puuid,tools.jackson.databind.JsonNode info) {
        var players=info.path("participants");
        var roster = new HashMap<Integer,Pick>();
        for (var p : players) {
            int number=p.path("participantId").asInt();
            if (number>0) roster.put(number,new Pick(p.path("championName").asString(""),p.path("teamId").asInt(),score(p)));
        }
        for (var me : players) {
            if (!puuid.equals(me.path("puuid").asString(""))) continue;
            String role=me.path("teamPosition").asString("");
            String opponent="";
            int rival=0;
            if (Set.of("TOP","JUNGLE","MIDDLE","BOTTOM","UTILITY").contains(role)) {
                for (var p : players) {
                    if (p.path("teamId").asInt()!=me.path("teamId").asInt() &&
                        role.equals(p.path("teamPosition").asString(""))) {
                        rival=p.path("participantId").asInt();
                        opponent=p.path("championName").asString("");
                        break;
                    }
                }
            }
            if (!me.path("win").isBoolean() || !me.path("championName").isString()) return null;
            return new Game(id,info.path("gameStartTimestamp").asLong(),info.path("gameDuration").asInt(),
                info.path("queueId").asInt(),me.path("championName").asString(),opponent,role,
                me.path("win").asBoolean(),me.path("kills").asInt(),me.path("deaths").asInt(),
                me.path("assists").asInt(),me.path("totalMinionsKilled").asInt()+me.path("neutralMinionsKilled").asInt(),
                me.path("participantId").asInt(),rival,info.path("mapId").asInt(),roster,
                gamePatch(info.path("gameVersion").asString("")));
        }
        return null;
    }
}

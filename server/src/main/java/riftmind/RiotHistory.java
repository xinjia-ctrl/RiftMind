package riftmind;

import java.io.IOException;
import java.net.*;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/v1/riot")
public class RiotHistory {
    public record Query(String riotId, int queue) {}
    public record Game(String id, long started, int seconds, int queue, String champion,
                       String opponent, String role, boolean win, int kills, int deaths, int assists, int cs, int player, int rival,
                       int mapId, Map<Integer,Pick> roster) {}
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
    record Reply(int status, String body, String retry) {}
    interface Transport { Reply get(String path) throws IOException, InterruptedException; }
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MATCH = "/lol/match/v5/matches/";
    private final Transport transport;
    private long retryAt;
    // Access is serialized by history/review. Never cache failures or share player data by match alone.
    private record PlayerMatch(String puuid,String match) {}
    private static class Recent<K,V> extends LinkedHashMap<K,V> {
        Recent() { super(32,0.75f,true); }
        @Override protected boolean removeEldestEntry(Map.Entry<K,V> eldest) { return size()>100; }
    }
    private final Recent<PlayerMatch,Game> gamesByPlayer=new Recent<>();
    private final Recent<String,List<Game>> snapshots=new Recent<>();
    @Autowired(required=false) private ReviewRedis shared;
    synchronized List<Game> snapshot(String key) {
        return shared==null?snapshots.get(key):shared.lookup(key);
    }
    private final Recent<ReviewQuery,MatchReview> timelines=new Recent<>();

    @Autowired
    public RiotHistory(Environment env) {
        this(client(env.getProperty("RIOT_API_KEY","").strip()));
    }
    RiotHistory(Transport transport) { this.transport = transport; }

    private static Transport client(String key) {
        if (key.isEmpty()) return null;
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
        return path -> {
            var req = HttpRequest.newBuilder(URI.create("https://asia.api.riotgames.com"+path))
                .timeout(Duration.ofSeconds(7)).header("X-Riot-Token",key).GET().build();
            var res = http.send(req,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new Reply(res.statusCode(),res.body(),res.headers().firstValue("Retry-After").orElse("60"));
        };
    }

    private static class Problem extends RuntimeException {
        final int status;
        Problem(int status,String message) { super(message); this.status=status; }
    }
    private static String segment(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+","%20");
    }
    private tools.jackson.databind.JsonNode read(String path) throws IOException, InterruptedException {
        if (retryAt>System.currentTimeMillis()) throw limited();
        var res = transport.get(path);
        if (res.status()==429) {
            int wait;
            try { wait = Integer.parseInt(res.retry()); } catch (NumberFormatException e) { wait=60; }
            retryAt=System.currentTimeMillis()+1000L*Math.max(1,wait);
            throw limited();
        }
        if (res.status()==401 || res.status()==403) throw new Problem(503,"Riot 密钥无效、已过期或权限不足。");
        if (res.status()==404) throw new Problem(404,path.endsWith("/timeline") ? "这场对局没有可用时间线。" : "未找到该账号，请核对游戏名和标签。");
        if (res.status()!=200) throw new Problem(502,"Riot 服务暂时不可用。");
        return JSON.readTree(res.body());
    }
    private Problem limited() {
        return new Problem(429,"Riot 请求已限流，请在 "+Math.max(1,(retryAt-System.currentTimeMillis()+999)/1000)+" 秒后重试。");
    }

    @PostMapping(value="/history",consumes="application/json")
    public synchronized ResponseEntity<?> history(@RequestBody Query query) {
        return respond(() -> {
            String[] id = Objects.toString(query.riotId(),"").strip().split("#",-1);
            if (id.length!=2 || Arrays.stream(id).anyMatch(s -> s.isBlank() || s.length()>64 ||
                s.strip().matches("\\.{1,2}") || s.chars().anyMatch(Character::isISOControl)) ||
                !Set.of(0,420,440).contains(query.queue()))
                throw new Problem(400,"请输入游戏名#标签，并选择有效队列。");
            String puuid=read("/riot/account/v1/accounts/by-riot-id/"+segment(id[0].strip())+"/"+segment(id[1].strip()))
                .path("puuid").asString("");
            if (!puuid.matches("[A-Za-z0-9_-]+")) throw new IOException();
            var ids=read(MATCH+"by-puuid/"+puuid+"/ids?start=0&count=5"+
                (query.queue()==0 ? "" : "&queue="+query.queue()));
            if (!ids.isArray()) throw new IOException();
            List<Game> games=new ArrayList<>();
            int skipped=0;
            for (var item : ids) {
                String match=item.asString("");
                if (!match.matches("JP1_[0-9]+")) continue;
                if (games.size()+skipped>=5) break;
                try {
                    var key=new PlayerMatch(puuid,match);
                    var game=gamesByPlayer.get(key);
                    if (game==null) {
                        game=parse(match,puuid,read(MATCH+match).path("info"));
                        if (game!=null) gamesByPlayer.put(key,game);
                    }
                    if (game==null) skipped++; else games.add(game);
                } catch (Problem e) {
                    if (e.status!=404) throw e;
                    skipped++;
                }
            }
            String snapshot=UUID.randomUUID().toString();
            if (shared!=null) shared.cache(snapshot,games);
            else snapshots.put(snapshot,List.copyOf(games));
            return Map.of("games",games,"skipped",skipped,"snapshot",snapshot);
        });
    }

    @PostMapping(value="/review",consumes="application/json")
    public synchronized ResponseEntity<?> review(@RequestBody ReviewQuery q) {
        return respond(() -> {
            if (q.id()==null || !q.id().matches("JP1_[0-9]{1,20}") || q.player()<1 || q.player()>10 ||
                q.rival()<0 || q.rival()>10 || q.rival()==q.player())
                throw new Problem(400,"无效的对局或参与者编号。");
            var cached=timelines.get(q);
            if (cached!=null) return cached;
            var frames=read(MATCH+q.id()+"/timeline").path("info").path("frames");
            var review=MatchReview.from(frames,q.player(),q.rival());
            if (review==null) throw new Problem(404,"缺少该玩家的时间线数据。");
            timelines.put(q,review);
            return review;
        });
    }

    interface Load { Object get() throws IOException, InterruptedException; }
    private ResponseEntity<?> respond(Load load) {
        var headers=new HttpHeaders();
        headers.setCacheControl("no-store");
        try {
            if (transport==null) throw new Problem(503,"请在后端设置 RIOT_API_KEY 后重启服务。");
            return ResponseEntity.ok().headers(headers).body(load.get());
        } catch (Problem e) {
            if (e.status==429) headers.set("Retry-After",Long.toString(Math.max(1,(retryAt-System.currentTimeMillis()+999)/1000)));
            return ResponseEntity.status(e.status).headers(headers).body(Map.of("error",e.getMessage()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ResponseEntity.status(503).headers(headers).body(Map.of("error","查询已中断。"));
        } catch (IOException | RuntimeException e) {
            return ResponseEntity.status(502).headers(headers).body(Map.of("error","无法获取战绩，请检查网络或稍后重试。"));
        }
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
                me.path("participantId").asInt(),rival,info.path("mapId").asInt(),roster);
        }
        return null;
    }
}

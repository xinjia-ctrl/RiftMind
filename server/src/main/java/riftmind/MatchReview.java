package riftmind;

import java.util.*;
import tools.jackson.databind.JsonNode;

public record MatchReview(List<Point> points, List<Integer> deaths, List<Event> events,List<Point> trend) {
    public MatchReview(List<Point> points,List<Integer> deaths,List<Event> events) {
        this(points,deaths,events,List.of());
    }
    public record Event(int seconds, String kind, int killer, int team, List<Integer> assists,
                        Integer x, Integer y) {}

    private static Event parseEvent(JsonNode e,int player) {
        int ms=e.path("timestamp").asInt(-1);
        if (ms<0) return null;
        String kind;
        switch (e.path("type").asString("")) {
            case "CHAMPION_KILL" -> {
                if (e.path("victimId").asInt()!=player) return null;
                kind="DEATH";
            }
            case "ELITE_MONSTER_KILL" -> {
                kind=e.path("monsterType").asString("");
                if (!Set.of("DRAGON","RIFTHERALD","BARON_NASHOR","HORDE","ATAKHAN").contains(kind)) return null;
                if (kind.equals("DRAGON") && "ELDER_DRAGON".equals(e.path("monsterSubType").asString("")))
                    kind="ELDER_DRAGON";
            }
            default -> { return null; }
        }
        int killer=e.path("killerId").asInt();
        var assists=new LinkedHashSet<Integer>();
        for (var a:e.path("assistingParticipantIds")) {
            int id=a.asInt();
            if (id>0 && id!=killer) assists.add(id);
        }
        var pos=e.path("position");
        boolean located=pos.path("x").isNumber() && pos.path("y").isNumber();
        return new Event(ms/1000,kind,killer,e.path("killerTeamId").asInt(),List.copyOf(assists),
            located ? pos.path("x").asInt() : null,located ? pos.path("y").asInt() : null);
    }

    public record Point(int seconds, int gold, int cs, int jungle, Integer goldDiff, Integer csDiff) {}
    private static boolean complete(JsonNode p) {
        return p.path("totalGold").asInt(-1)>=0 && p.path("minionsKilled").asInt(-1)>=0
            && p.path("jungleMinionsKilled").asInt(-1)>=0;
    }
    private static int cs(JsonNode p) {
        return p.path("minionsKilled").asInt()+p.path("jungleMinionsKilled").asInt();
    }

    static MatchReview from(JsonNode frames, int player, int opponent) {
        if (!frames.isArray() || frames.size()==0) return null;
        var points = new TreeMap<Integer,Point>();
        var trend = new TreeMap<Integer,Point>();
        var events = new ArrayList<Event>();
        boolean found=false;
        for (var frame : frames) {
            for (var event : frame.path("events")) {
                var parsed=parseEvent(event,player);
                if (parsed!=null) events.add(parsed);
            }
            var players=frame.path("participantFrames");
            var me=players.path(String.valueOf(player));
            if (!complete(me)) continue;
            found=true;
            int ms=frame.path("timestamp").asInt(-1);
            // Riot 的实际采样点可能略晚于整分钟，保留实际时间，拒绝过早的结算帧。
            int minute=Math.round(ms/60000f);
            if (ms<0 || ms<minute*60000L || ms>minute*60000L+10000) continue;
            var other=players.path(String.valueOf(opponent));
            boolean compare=opponent>0 && complete(other);
            int gold=me.path("totalGold").asInt();
            var point=new Point(ms/1000,gold,cs(me),me.path("jungleMinionsKilled").asInt(),
                compare ? gold-other.path("totalGold").asInt() : null,compare ? cs(me)-cs(other) : null);
            trend.putIfAbsent(minute,point);
            if (minute==5 || minute==10 || minute==15) points.putIfAbsent(minute,point);
        }
        events.sort(Comparator.comparingInt(Event::seconds));
        var deaths=events.stream().filter(e->e.kind().equals("DEATH")).map(Event::seconds).toList();
        return found ? new MatchReview(List.copyOf(points.values()),deaths,events,List.copyOf(trend.values())) : null;
    }
}

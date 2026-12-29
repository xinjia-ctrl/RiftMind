package riftmind;

import java.util.*;
import tools.jackson.databind.JsonNode;

public record MatchReview(List<Point> points, List<Integer> deaths, List<Event> events,List<Point> trend,
                          List<Trade> trades,List<Takedown> takedowns) {
    // Null denotes legacy reports without this channel. Keep deaths and objectives separate.
    public MatchReview(List<Point> points,List<Integer> deaths,List<Event> events,List<Point> trend,List<Trade> trades) {
        this(points,deaths,events,trend,trades,null);
    }
    public record Takedown(int seconds,int actor,int victim,String kind) {}

    private static void collectTakedowns(JsonNode event,int player,int rival,List<Takedown> out) {
        if (!"CHAMPION_KILL".equals(event.path("type").asString(""))) return;
        int ms=integer(event,"timestamp"), victim=integer(event,"victimId"), killer=integer(event,"killerId");
        if (ms<0 || victim<1 || victim>10) return;
        for (int actor:new int[]{player,rival}) {
            if (actor<=0 || actor>10 || actor==victim) continue;
            if (actor==killer) out.add(new Takedown(ms/1000,actor,victim,"KILL"));
            else for (var assist:event.path("assistingParticipantIds")) {
                if (assist.isIntegralNumber() && assist.asInt()==actor) {
                    out.add(new Takedown(ms/1000,actor,victim,"ASSIST"));
                    break;
                }
            }
        }
    }

    public MatchReview(List<Point> points,List<Integer> deaths,List<Event> events,List<Point> trend) {
        this(points,deaths,events,trend,List.of());
    }
    public record Trade(int ms,String kind,int item,boolean undone,boolean matched) {}
    private static int integer(JsonNode e,String field) {
        var n=e.path(field);
        return n.isIntegralNumber() && n.canConvertToInt()?n.asInt():-1;
    }

    private static Trade trade(JsonNode e,int player) {
        if (integer(e,"participantId")!=player) return null;
        int ms=integer(e,"timestamp");
        if (ms<0) return null;
        String type=e.path("type").asString("");
        int item=integer(e,"itemId");
        if (type.equals("ITEM_UNDO")) {
            int before=integer(e,"beforeId"),after=integer(e,"afterId");
            if (before>0 && after==0) return new Trade(ms,"UNDO_BUY",before,false,false);
            if (after>0 && before==0) return new Trade(ms,"UNDO_SELL",after,false,false);
            return null;
        }
        if (item<=0) return null;
        return switch(type) {
            case "ITEM_PURCHASED" -> new Trade(ms,"BUY",item,false,false);
            case "ITEM_SOLD" -> new Trade(ms,"SELL",item,false,false);
            default -> null;
        };
    }

    // Sort stably before matching. Repeated copies of a component undo newest first.
    private static List<Trade> reconcile(List<Trade> trades) {
        trades.sort(Comparator.comparingInt(Trade::ms));
        var buys=new HashMap<Integer,Deque<Integer>>();
        var sales=new HashMap<Integer,Deque<Integer>>();
        for (int i=0;i<trades.size();i++) {
            Trade t=trades.get(i);
            var pending=t.kind().endsWith("BUY")?buys:sales;
            var stack=pending.computeIfAbsent(t.item(),k->new ArrayDeque<>());
            if (!t.kind().startsWith("UNDO_")) stack.push(i);
            else if (!stack.isEmpty()) {
                int index=stack.pop();
                Trade original=trades.get(index);
                trades.set(index,new Trade(original.ms(),original.kind(),original.item(),true,false));
                trades.set(i,new Trade(t.ms(),t.kind(),t.item(),false,true));
            }
        }
        return List.copyOf(trades);
    }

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
        var trades = new ArrayList<Trade>();
        var takedowns = new ArrayList<Takedown>();
        boolean found=false;
        for (var frame : frames) {
            for (var event : frame.path("events")) {
                collectTakedowns(event,player,opponent,takedowns);
                var transaction=trade(event,player);
                if (transaction!=null) trades.add(transaction);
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
        takedowns.sort(Comparator.comparingInt(Takedown::seconds));
        events.sort(Comparator.comparingInt(Event::seconds));
        var deaths=events.stream().filter(e->e.kind().equals("DEATH")).map(Event::seconds).toList();
        return found ? new MatchReview(List.copyOf(points.values()),deaths,events,List.copyOf(trend.values()),reconcile(trades),List.copyOf(takedowns)) : null;
    }
}

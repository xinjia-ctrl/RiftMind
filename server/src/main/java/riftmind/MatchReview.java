package riftmind;

import java.util.*;
import tools.jackson.databind.JsonNode;

public record MatchReview(List<Point> points, List<Integer> deaths) {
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
        var deaths = new ArrayList<Integer>();
        boolean found=false;
        for (var frame : frames) {
            for (var event : frame.path("events")) {
                int time=event.path("timestamp").asInt(-1);
                if (time>=0 && "CHAMPION_KILL".equals(event.path("type").asString("")) &&
                    event.path("victimId").asInt()==player) deaths.add(time/1000);
            }
            var players=frame.path("participantFrames");
            var me=players.path(String.valueOf(player));
            if (!complete(me)) continue;
            found=true;
            int ms=frame.path("timestamp").asInt(-1);
            // Riot 的实际采样点可能略晚于整分钟，保留实际时间，拒绝过早的结算帧。
            int minute=Math.round(ms/60000f);
            if ((minute!=5 && minute!=10 && minute!=15) || ms<minute*60000 || ms>minute*60000+10000) continue;
            var other=players.path(String.valueOf(opponent));
            boolean compare=opponent>0 && complete(other);
            int gold=me.path("totalGold").asInt();
            points.putIfAbsent(minute,new Point(ms/1000,gold,cs(me),me.path("jungleMinionsKilled").asInt(),
                compare ? gold-other.path("totalGold").asInt() : null,compare ? cs(me)-cs(other) : null));
        }
        deaths.sort(Integer::compare);
        return found ? new MatchReview(List.copyOf(points.values()),deaths) : null;
    }
}

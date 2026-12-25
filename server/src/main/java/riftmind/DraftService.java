package riftmind;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import riftmind.Catalog.*;

@Service
public class DraftService {
    public record Member(String id, Integer rank) {}
    public record Request(Integer lane, List<Member> members, String enemy, String intended, List<String> unavailable,
                          List<String> allies, List<String> opponents) {}
    public record Candidate(String id, int rank, Pick counter, Ban threat, boolean matchup, Lineup.Fit fit) {}
    public record Reason(String ally, String why, String reply) {}
    public record Target(String id, List<Reason> reasons) {}
    public record Result(List<Target> bans, List<Candidate> picks) {}

    private final CatalogStore store;
    public DraftService(CatalogStore store) { this.store = store; }

    private static void require(boolean valid) {
        if (!valid) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请检查英雄池、位置和已选禁英雄");
    }

    private static List<String> side(Catalog data, List<String> ids, Set<String> excluded) {
        if (ids == null) return List.of();
        require(ids.size() <= 4);
        for (String id : ids) {
            require(id != null && excluded.add(id));
            data.hero(id);
        }
        return ids;
    }

    public Result recommend(Request request) {
        Catalog data = store.current();
        int size = data.snapshot().heroes().size();
        require(request.lane() != null && request.lane() >= 0 && request.lane() <= 5);
        require(request.members() != null && request.members().size() <= size);
        require(request.unavailable() != null && request.unavailable().size() <= size);
        var excluded = new HashSet<String>();
        for (String id : request.unavailable()) {
            require(id != null && excluded.add(id));
            data.hero(id);
        }
        Hero enemy = request.enemy() == null ? null : data.hero(request.enemy());
        if (enemy != null) require(excluded.add(enemy.id()) && request.intended() == null);
        var allies = side(data, request.allies(), excluded);
        var opponents = new ArrayList<>(side(data, request.opponents(), excluded));
        if (enemy != null) opponents.add(enemy.id());
        var lineup = new Lineup(allies, opponents);
        var weights = new LinkedHashMap<String,Integer>();
        var seen = new HashSet<String>();
        for (Member m : request.members()) {
            require(m != null && m.id() != null && seen.add(m.id()));
            require(m.rank() != null && m.rank() >= 0 && m.rank() <= 2);
            Hero h = data.hero(m.id());
            if (excluded.contains(m.id())) continue;
            if (request.lane() == 0 || h.roles().contains(request.lane().toString()))
                weights.put(m.id(), 3 - m.rank());
        }
        var candidates = allies.isEmpty() && opponents.isEmpty()
            ? List.<Candidate>of() : picks(data, weights, enemy, lineup);
        if (enemy != null) return new Result(List.of(), candidates);
        if (request.intended() != null) {
            require(weights.containsKey(request.intended()));
            weights.keySet().retainAll(Set.of(request.intended()));
        }

        var reasons = new LinkedHashMap<String,List<Reason>>();
        var scores = new HashMap<String,Integer>();
        for (String id : weights.keySet()) {
            int priority = 0;
            for (Ban ban : data.hero(id).bans()) {
                int factor = priority++ == 0 ? 2 : 1;
                if (excluded.contains(ban.target()) || ban.target().equals(request.intended())) continue;
                scores.merge(ban.target(), weights.get(id) * factor, Integer::sum);
                reasons.computeIfAbsent(ban.target(), k -> new ArrayList<>())
                    .add(new Reason(id,ban.why(),ban.reply()));
            }
        }
        var targets = reasons.keySet().stream()
            .sorted(Comparator.<String>comparingInt(scores::get).reversed())
            .limit(3).map(id -> new Target(id,reasons.get(id))).toList();
        return new Result(targets,candidates);
    }

    private static List<Candidate> picks(Catalog data, Map<String,Integer> weights, Hero enemy, Lineup lineup) {
        var candidates = new ArrayList<Candidate>();
        for (String id : weights.keySet()) {
            var counter = enemy == null ? null : enemy.picks().stream().filter(p -> id.equals(p.ours())).findFirst().orElse(null);
            var threat = enemy == null ? null : data.hero(id).bans().stream().filter(b -> enemy.id().equals(b.target())).findFirst().orElse(null);
            candidates.add(new Candidate(id,3 - weights.get(id),counter,threat,
                enemy != null && !data.matches(id,enemy.id()).isEmpty(), lineup.evaluate(id)));
        }
        // 克制与风险证据相互抵消。攻略篇数不参与排序，同分保留用户顺序。
        candidates.sort(Comparator.comparingInt((Candidate c) ->
            c.rank() - c.fit().bonus() + (c.threat() == null ? 0 : 2) - (c.counter() == null ? 0 : 2))
            .thenComparingInt(Candidate::rank));
        return candidates;
    }
}

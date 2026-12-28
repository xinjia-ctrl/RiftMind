package riftmind;

import java.util.*;
import java.util.stream.Stream;
import java.io.IOException;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;

import org.springframework.web.server.ResponseStatusException;

public class Catalog {
    public record Ban(String target, String why, String reply) {}
    public record Pick(String ours, String plan, String risk) {}
    public record Build(List<String> levels, List<Integer> items, String rune, String secondary, String gearNote, String runeNote) {}
    public record Hero(String id, String roles, String name, String title, List<String> aliases,
                       List<String> guide, List<Ban> bans, List<Pick> picks, Build build) {
        private static final String JUNGLE_ROLE = "2";
        boolean canJungle() { return roles.contains(JUNGLE_ROLE); }
    }
    public record Match(String ally, String enemy, String title, List<String> steps) {}
    public record Snapshot(List<Hero> heroes, List<Match> matches, Map<String,String> labels) {}

    private final Snapshot snapshot;
    private final Map<String,Hero> index = new HashMap<>();

    static Snapshot bundled() throws IOException {
        try (var input = new ClassPathResource("catalog.json").getInputStream()) {
            return JsonMapper.builder().build().readValue(input, Snapshot.class);
        }
    }

    Catalog(Snapshot snapshot) {
        this.snapshot = snapshot;
        for (Hero h : snapshot.heroes()) {
            if (index.put(h.id(), h) != null) throw new IllegalStateException("重复英雄 " + h.id());
        }
        for (Match m : snapshot.matches()) {
            hero(m.ally());
            hero(m.enemy());
        }
    }
    Snapshot snapshot() { return snapshot; }

    Hero hero(String id) {
        var h = index.get(id);
        if (h == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "英雄未收录");
        return h;
    }
    private static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[ .·'’-]", "");
    }
    List<Hero> search(String query, int lane, boolean detailed) {
        if (lane < 0 || lane > 5) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "位置范围 0 到 5");
        String q = normalize(query);
        return snapshot.heroes().stream()
            .filter(h -> lane == 0 || h.roles().contains(String.valueOf(lane)))
            .filter(h -> !detailed || !h.guide().isEmpty())
            .filter(h -> q.isEmpty() || Stream.concat(Stream.of(h.id(),h.name(),h.title()),h.aliases().stream())
                .map(Catalog::normalize).anyMatch(s -> s.contains(q)))
            .toList();
    }
    List<Match> matches(String ally, String enemy) {
        return snapshot.matches().stream()
            .filter(m -> ally.isBlank() || ally.equals(m.ally()))
            .filter(m -> enemy.isBlank() || enemy.equals(m.enemy())).toList();
    }
}

package riftmind;

import java.io.IOException;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import riftmind.Catalog.*;

@RestController
@RequestMapping("/api/v1")
public class BattleCards {
    private final CatalogStore store;
    private final Map<String,String> jungle;

    public BattleCards(CatalogStore store) throws IOException {
        this.store = store;
        try (var input = new ClassPathResource("jungle.json").getInputStream()) {
            var mapper = JsonMapper.builder().build();
            jungle = mapper.readValue(input, new tools.jackson.core.type.TypeReference<Map<String,String>>() {});
        }
    }

    String gank(String id) { return jungle.get(id); }

    public record Card(Match matchup, Ban threat, Pick counter, String opening, String combo,
                       String teamfight, String mistake, List<String> levels, String rune, String gank) {}

    @GetMapping("/battle-card")
    public Card card(@RequestParam("ally") String ally, @RequestParam("enemy") String enemy,
                     @RequestParam(value="jungler", defaultValue="") String jungler) {
        if (ally.equals(enemy) || ally.equals(jungler) || enemy.equals(jungler))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"英雄不能重复");
        return build(store.current(),ally,enemy,jungler);
    }

    Card build(Catalog data,String ally,String enemy,String jungler) {
        Hero ours = data.hero(ally);
        Hero theirs = data.hero(enemy);
        if (!jungler.isEmpty() && (!data.hero(jungler).roles().contains("2") || !jungle.containsKey(jungler)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"未收录该打野");
        Match matchup = data.matches(ally,enemy).stream().findFirst().orElse(null);
        Ban threat = ours.bans().stream().filter(b -> b.target().equals(enemy)).findFirst().orElse(null);
        Pick counter = theirs.picks().stream().filter(p -> p.ours().equals(ally)).findFirst().orElse(null);
        var tips = ours.guide();
        var build = ours.build();
        return new Card(matchup,threat,counter,tip(tips,1),tip(tips,2),tip(tips,4),tip(tips,5),
            build == null ? List.of() : build.levels().stream().limit(3).toList(),
            build == null ? null : build.rune(),jungle.get(jungler));
    }

    private static String tip(List<String> tips, int i) {
        return tips.size() > i ? tips.get(i) : null;
    }
}

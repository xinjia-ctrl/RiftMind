package riftmind;

import java.util.List;
import org.springframework.web.bind.annotation.*;
import riftmind.Catalog.*;

@RestController
@RequestMapping("/api/v1")
public class GuideApi {
    private final Catalog data;
    public GuideApi(Catalog data) { this.data = data; }

    @GetMapping("/catalog")
    public Snapshot catalog() { return data.snapshot(); }

    @GetMapping("/heroes")
    public List<Hero> heroes(@RequestParam(value="q",defaultValue="") String q,
                             @RequestParam(value="lane",defaultValue="0") int lane,
                             @RequestParam(value="detailed",defaultValue="false") boolean detailed) {
        return data.search(q, lane, detailed);
    }
    @GetMapping("/heroes/{id}")
    public Hero hero(@PathVariable("id") String id) { return data.hero(id); }

    @GetMapping("/matchups")
    public List<Match> matchups(@RequestParam(value="ally",defaultValue="") String ally,
                                @RequestParam(value="enemy",defaultValue="") String enemy) {
        return data.matches(ally, enemy);
    }
}

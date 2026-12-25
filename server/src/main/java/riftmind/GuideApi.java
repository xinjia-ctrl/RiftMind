package riftmind;

import java.util.List;
import org.springframework.web.bind.annotation.*;
import riftmind.Catalog.*;

@RestController
@RequestMapping("/api/v1")
public class GuideApi {
    private final CatalogStore data;
    private final DraftService draft;
    public GuideApi(CatalogStore data, DraftService draft) {
        this.data = data;
        this.draft = draft;
    }

    @PostMapping("/draft")
    public DraftService.Result recommend(@RequestBody DraftService.Request request) {
        return draft.recommend(request);
    }

    @GetMapping("/catalog")
    public org.springframework.http.ResponseEntity<Snapshot> catalog() {
        return org.springframework.http.ResponseEntity.ok()
            .header("X-RiftMind-Source", data.source()).body(data.current().snapshot());
    }

    @GetMapping("/heroes")
    public List<Hero> heroes(@RequestParam(value="q",defaultValue="") String q,
                             @RequestParam(value="lane",defaultValue="0") int lane,
                             @RequestParam(value="detailed",defaultValue="false") boolean detailed) {
        return data.current().search(q, lane, detailed);
    }
    @GetMapping("/heroes/{id}")
    public Hero hero(@PathVariable("id") String id) { return data.current().hero(id); }

    @GetMapping("/matchups")
    public List<Match> matchups(@RequestParam(value="ally",defaultValue="") String ally,
                                @RequestParam(value="enemy",defaultValue="") String enemy) {
        return data.current().matches(ally, enemy);
    }
}

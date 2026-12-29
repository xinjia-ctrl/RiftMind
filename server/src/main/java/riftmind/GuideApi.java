package riftmind;

import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import riftmind.Catalog.*;

@RestController
@RequestMapping("/api/v1")
public class GuideApi {
    private final CatalogStore data;
    private final DraftService draft;
    public record Capabilities(boolean riot,boolean deepseek,boolean vector,boolean localCoach) {}
    private final Capabilities capabilities;

    public GuideApi(CatalogStore data, DraftService draft, RiotClient riot, DeepSeek model, VectorIndex vectors, CoachModel planner) {
        capabilities = new Capabilities(riot.configured(),model.configured(),vectors.enabled(),planner.local!=null);
        this.data = data;
        this.draft = draft;
    }

    // These flags describe configuration only. Never send a paid probe or expose a key.
    @GetMapping("/capabilities")
    public ResponseEntity<Capabilities> capabilities() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(capabilities);
    }

    @PostMapping("/draft")
    public DraftService.Result recommend(@RequestBody DraftService.Request request) {
        return draft.recommend(request);
    }

    @GetMapping("/catalog")
    public ResponseEntity<Snapshot> catalog() {
        return ResponseEntity.ok()
            .header("X-RiftMind-Source", data.source()).header("X-RiftMind-Patch",Knowledge.PATCH).body(data.current().snapshot());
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

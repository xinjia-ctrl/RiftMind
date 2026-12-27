package riftmind;

import org.springframework.web.bind.annotation.*;

@RestController
final class KnowledgeController {
    private final Knowledge knowledge;

    KnowledgeController(Knowledge knowledge) { this.knowledge=knowledge; }

    @GetMapping("/api/v1/knowledge")
    Knowledge.Result search(@RequestParam("q") String query,
                         @RequestParam(value="patch",defaultValue=Knowledge.PATCH) String patch,
                         @RequestParam(value="kind",defaultValue="") String kind,
                         @RequestParam(value="keywordOnly",defaultValue="false") boolean keywordOnly) {
        return knowledge.search(query,patch,kind,keywordOnly);
    }
}

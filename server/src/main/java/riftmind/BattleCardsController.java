package riftmind;

import org.springframework.web.bind.annotation.*;

@RestController
final class BattleCardsController {
    private final BattleCards cards;

    BattleCardsController(BattleCards cards) { this.cards=cards; }

    @GetMapping("/api/v1/battle-card")
    BattleCards.Card card(@RequestParam("ally") String ally, @RequestParam("enemy") String enemy,
                     @RequestParam(value="jungler", defaultValue="") String jungler) {
        return cards.card(ally,enemy,jungler);
    }
}

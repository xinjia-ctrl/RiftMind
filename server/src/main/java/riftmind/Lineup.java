package riftmind;

import java.util.*;

// 只标记典型能力，未标记的英雄不推断伤害类型或能力。
record Lineup(List<String> allies, List<String> opponents) {
    private static final Set<String> PHYSICAL = tags("Aatrox Akshan Ambessa Aphelios Ashe Belveth Briar Caitlyn Corki Darius Draven Fiora Gangplank Garen Gnar Graves Illaoi Irelia JarvanIV Jayce Jhin Jinx Kalista Kayn Khazix Kindred Kled LeeSin Lucian MasterYi MissFortune Naafiri Nilah Nocturne Olaf Pantheon Pyke Qiyana Quinn RekSai Rengar Riven Samira Senna Sett Sivir Smolder Talon Tristana Trundle Tryndamere Twitch Urgot Vi Viego MonkeyKing Xayah XinZhao Yasuo Yorick Yunara Zed Zeri");
    private static final Set<String> MAGIC = tags("Ahri Akali Amumu Anivia Annie AurelionSol Aurora Azir Brand Cassiopeia Chogath Diana Ekko Elise Evelynn Fiddlesticks Fizz Galio Gragas Gwen Heimerdinger Hwei Karthus Kassadin Katarina Kennen Leblanc Lillia Lissandra Lux Malphite Malzahar Mel Mordekaiser Neeko Nidalee Nunu Orianna Rumble Ryze Seraphine Singed Swain Sylas Syndra Taliyah Teemo TwistedFate Veigar Velkoz Vex Viktor Vladimir Xerath Zac Ziggs Zoe Zyra");
    private static final Set<String> FRONT = tags("Alistar Amumu Braum Chogath DrMundo Galio Gragas KSante Leona Malphite Maokai Nautilus Nunu Ornn Poppy Rammus Rell Sejuani Shen Sion Skarner TahmKench Taric Volibear Zac");
    private static final Set<String> ENGAGE = tags("Alistar Amumu Ashe Blitzcrank Camille Diana Fiddlesticks Gnar Gragas Hecarim JarvanIV Kennen Kled Leona Lissandra Malphite Maokai Nautilus Neeko Ornn Rakan Rell Sejuani Sion Skarner Thresh Vi MonkeyKing Zac");
    private static final Set<String> DIVE = tags("Akali Ambessa Briar Camille Diana Ekko Evelynn Fizz Hecarim Irelia JarvanIV Jax Kassadin Katarina Kayn Khazix Kled Leblanc Naafiri Nocturne Qiyana Rengar Talon Vi Viego MonkeyKing Yone Zac Zed");
    private static final Set<String> PEEL = tags("Alistar Anivia Braum Galio Gragas Ivern Janna Lulu Milio Morgana Nami Poppy Renata Shen TahmKench Taliyah Taric Thresh Zilean");

    private static Set<String> tags(String ids) { return Set.of(ids.split(" ")); }
    private long count(Set<String> tag) { return allies.stream().filter(tag::contains).count(); }

    record Profile(List<String> engage,List<String> dive,List<String> peel,List<String> front,
                   List<String> physical,List<String> magic) {}

    static Profile profile(List<String> ids) {
        return new Profile(with(ids,ENGAGE),with(ids,DIVE),with(ids,PEEL),with(ids,FRONT),
            with(ids,PHYSICAL),with(ids,MAGIC));
    }

    private static List<String> with(List<String> ids,Set<String> tag) {
        return ids.stream().filter(tag::contains).toList();
    }

    record Fit(int bonus, List<String> reasons) {}

    Fit evaluate(String id) {
        var reasons = new ArrayList<String>();
        if (count(PHYSICAL) >= 2 && count(MAGIC) == 0 && MAGIC.contains(id))
            reasons.add("队友偏物理，补充魔法伤害");
        if (count(MAGIC) >= 2 && count(PHYSICAL) == 0 && PHYSICAL.contains(id))
            reasons.add("队友偏魔法，补充物理伤害");
        if (allies.size() >= 2 && count(FRONT) == 0 && FRONT.contains(id))
            reasons.add("补前排，替后排承担第一波伤害");
        if (allies.size() >= 2 && count(ENGAGE) == 0 && ENGAGE.contains(id))
            reasons.add(id.equals("Gnar") ? "补开团，需提前控怒变大" : "补主动开团手段");
        if (opponents.stream().filter(DIVE::contains).count() >= 2 && count(PEEL) == 0 && PEEL.contains(id))
            reasons.add("敌方多突进，留技能保护后排");
        return new Fit(Math.min(2, reasons.size()), reasons);
    }
}

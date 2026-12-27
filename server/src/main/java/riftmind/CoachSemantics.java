package riftmind;

import java.util.*;
import java.util.regex.Pattern;

/** 先从英雄附近的角色标记提取约束，再校验模型给出的角色和检索任务。 */
record CoachSemantics(Intent intent,String ally,String enemy,String enemyJungler,
                      List<String> opponents,List<Topic> topics) {
    enum Intent { MATCHUP_ANALYSIS, MATCHUP_COMPARISON }
    enum Topic { LANING, ANTI_GANK, DIFFICULTY }

    private static final Pattern SELF=Pattern.compile("(?:我(?:方)?(?:上单|上路)?(?:玩|拿|选|用|是|锁定|锁了)|我这边是|本人玩)(?:的|了)?$");
    private static final Pattern OPPONENT=Pattern.compile("(?:对线|对上|对位|对手|对面|敌方上单|对方上单)(?:是|选了|玩|拿)?$");
    private static final Pattern JUNGLE=Pattern.compile("(?:(?:敌方|对方|对面)?打野(?:英雄)?(?:是|为|选了|玩|拿)?|敌方野区是)$");
    private static final Pattern GANKER=Pattern.compile("^(?:来抓|抓我|绕后|gank|负责打野|是敌方打野)");

    record Roles(List<String> ids,String self,String opponent,String jungle) {
        List<String> except(String role) {
            return ids.stream().filter(id->!id.equals(role)).toList();
        }
    }

    static Roles roles(String q,List<Knowledge.Mention> mentions) {
        String self=null,opponent=null,jungle=null,attacker=null;
        int end=0;
        for (int i=0;i<mentions.size();i++) {
            var m=mentions.get(i);
            String before=q.substring(end,m.start());
            end=m.end();
            String after=q.substring(end,i+1<mentions.size()?mentions.get(i+1).start():q.length());
            if (after.matches("^(打|对线|对上|面对)$")) attacker=m.id();
            if (JUNGLE.matcher(before).find()) jungle=m.id();
            else if (SELF.matcher(before).find() || after.matches("^(是我|由我玩|是我玩的).*")) self=m.id();
            else if (OPPONENT.matcher(before).find() || after.startsWith("是对手")) opponent=m.id();
            else if (GANKER.matcher(after).find()) jungle=m.id();
        }
        var ids=mentions.stream().map(Knowledge.Mention::id).distinct().toList();
        return new Roles(ids,self==null?attacker:self,opponent,jungle);
    }

    static CoachSemantics local(Catalog c,String q,Roles roles) {
        var ids=roles.ids();
        if (CoachComparison.difficulty(q) && roles.jungle()==null) {
            String ally=roles.self();
            if (ally==null) return null;
            return new CoachSemantics(Intent.MATCHUP_COMPARISON,ally,null,null,roles.except(ally),List.of(Topic.DIFFICULTY));
        }
        String jungle=roles.jungle();
        if (jungle==null && CoachDialogue.gankQuestion(q)) {
            var candidates=ids.stream().filter(id->!id.equals(roles.self()) && !id.equals(roles.opponent())
                && c.hero(id).roles().contains("2")).toList();
            if (candidates.size()==1) jungle=candidates.get(0);
        }
        if (jungle==null) return null;
        var lane=roles.except(jungle);
        String ally=roles.self();
        if (ally==null && roles.opponent()!=null)
            ally=lane.get(0).equals(roles.opponent())?lane.get(1):lane.get(0);
        if (ally==null) return null;
        String enemy=lane.get(0).equals(ally)?lane.get(1):lane.get(0);
        return new CoachSemantics(Intent.MATCHUP_ANALYSIS,ally,enemy,jungle,List.of(),List.of(Topic.LANING,Topic.ANTI_GANK));
    }

    boolean valid(Catalog c,Roles roles,String q) {
        if (intent==null || ally==null || !roles.ids().contains(ally) || topics==null
                || (roles.self()!=null && !roles.self().equals(ally))) return false;
        if (intent==Intent.MATCHUP_COMPARISON) {
            return enemy==null && enemyJungler==null && roles.jungle()==null
                && opponents!=null && opponents.equals(roles.except(ally)) && topics.equals(List.of(Topic.DIFFICULTY));
        }
        return (!CoachComparison.difficulty(q) || roles.jungle()!=null) && enemy!=null && enemyJungler!=null
            && (opponents==null || opponents.isEmpty())
            && (roles.opponent()==null || roles.opponent().equals(enemy))
            && (roles.jungle()==null || roles.jungle().equals(enemyJungler))
            && new HashSet<>(List.of(ally,enemy,enemyJungler)).equals(new HashSet<>(roles.ids()))
            && c.hero(enemyJungler).roles().contains("2")
            && topics.size()==2 && topics.containsAll(List.of(Topic.LANING,Topic.ANTI_GANK));
    }
}

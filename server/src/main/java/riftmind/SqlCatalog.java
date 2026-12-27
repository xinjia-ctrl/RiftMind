package riftmind;

import java.sql.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;
import riftmind.Catalog.*;

final class SqlCatalog {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    // MySQL 的建表会隐式提交，建表与首批数据写入分开执行。
    static void initialize(Connection db, Snapshot seed) throws Exception {
        String ddl = new ClassPathResource("schema.sql").getContentAsString(StandardCharsets.UTF_8);
        try (var statement = db.createStatement()) {
            for (String sql : ddl.split(";")) if (!sql.isBlank()) statement.execute(sql.trim());
        }
        db.setAutoCommit(false);
        try {
            boolean empty;
            try (var s = db.createStatement(); var rows = s.executeQuery("SELECT 1 FROM rm_hero LIMIT 1")) {
                empty = !rows.next();
            }
            if (empty) insert(db, seed);
            fillMissingGuides(db, seed, empty ? null : read(db));
            upgradeMatchups(db,seed,empty);
            upgradeTopLane(db,seed,empty);
            Snapshot saved = read(db);
            if (empty && !saved.equals(seed)) throw new SQLException("导入校验失败");
            db.commit();
        } catch (Exception failure) {
            db.rollback();
            throw failure;
        } finally {
            db.setAutoCommit(true);
        }
    }

    // 按双方英雄去重，保留编辑稿和原顺序。恢复历史后不再重复导入。
    private static void upgradeMatchups(Connection db, Snapshot seed, boolean empty) throws SQLException {
        try (var s = db.createStatement()) {
            try (var rows = s.executeQuery("SELECT 1 FROM rm_migration WHERE migration_id='matchups-1.2'")) {
                if (rows.next()) return;
            }
            if (!empty) appendMatchups(db,seed,heroIds(db),Set.of());
            s.executeUpdate("INSERT INTO rm_migration VALUES ('matchups-1.2')");
        }
    }

    // 只迁移本批新增的业务键。正文始终取自内置目录，不覆盖编辑稿或恢复已删除的旧条目。
    private static void upgradeTopLane(Connection db, Snapshot seed, boolean empty) throws SQLException {
        try (var s=db.createStatement()) {
            try (var rows=s.executeQuery("SELECT 1 FROM rm_migration WHERE migration_id='top-lane-20261227'")) {
                if (rows.next()) return;
            }
            if (!empty) appendTopLane(db,seed);
            s.executeUpdate("INSERT INTO rm_migration VALUES ('top-lane-20261227')");
        }
    }

    private static void appendTopLane(Connection db,Snapshot seed) throws SQLException {
        var pairs=Set.of("Gnar/Udyr","Gnar/Yorick","Gnar/Jax","Gnar/DrMundo","Gnar/Rumble",
            "Rumble/Camille","Rumble/Yorick","Rumble/Kled","Rumble/Darius","Rumble/DrMundo",
            "Rumble/Malphite","Camille/Renekton","Camille/Poppy","Camille/Yorick");
        var bans=Set.of("Gnar/Malphite","Gnar/Camille","Rumble/Kled","Rumble/Darius","Camille/Renekton","Camille/Poppy");
        var ids=heroIds(db);
        appendMatchups(db,seed,ids,pairs);
        var advice=new HashSet<String>();
        var next=new HashMap<String,Integer>();
        try (var s=db.createStatement()) {
            try (var r=s.executeQuery("SELECT hero_id,kind,opponent,seq_no FROM rm_advice")) {
                while (r.next()) {
                    String group=r.getString(1)+"/"+r.getString(2);
                    advice.add(group+"/"+r.getString(3));
                    next.merge(group,r.getInt(4)+1,Math::max);
                }
            }
        }
        try (var a=db.prepareStatement("INSERT INTO rm_advice VALUES (?,?,?,?,?,?)")) {
            for (var h:seed.heroes()) {
                if (!ids.contains(h.id())) continue;
                for (var x:h.bans()) {
                    String key=h.id()+"/"+x.target();
                    if (!bans.contains(key) || !ids.contains(x.target())) continue;
                    String group=h.id()+"/ban";
                    if (advice.add(group+"/"+x.target()))
                        add(a,h.id(),"ban",next.merge(group,1,Integer::sum)-1,x.target(),x.why(),x.reply());
                }
                for (var x:h.picks()) {
                    String key=h.id()+"/"+x.ours();
                    // 波比的反选条目在上一版已经存在。
                    if (!bans.contains(key) || key.equals("Camille/Poppy") || !ids.contains(x.ours())) continue;
                    String group=h.id()+"/pick";
                    if (advice.add(group+"/"+x.ours()))
                        add(a,h.id(),"pick",next.merge(group,1,Integer::sum)-1,x.ours(),x.plan(),x.risk());
                }
            }
            a.executeBatch();
        }
    }

    private static Set<String> heroIds(Connection db) throws SQLException {
        var ids=new HashSet<String>();
        try (var s=db.createStatement();var r=s.executeQuery("SELECT id FROM rm_hero")) {
            while (r.next()) ids.add(r.getString(1));
        }
        return ids;
    }

    private static void appendMatchups(Connection db,Snapshot seed,Set<String> ids,Set<String> pairs) throws SQLException {
        var existing=new HashSet<String>();
        int seq=-1;
        try (var s=db.createStatement();var r=s.executeQuery("SELECT ally,enemy,seq_no FROM rm_matchup")) {
            while (r.next()) {
                existing.add(r.getString(1)+"/"+r.getString(2));
                seq=Math.max(seq,r.getInt(3));
            }
        }
        try (var m=db.prepareStatement("INSERT INTO rm_matchup VALUES (?,?,?,?,?)")) {
            for (var x:seed.matches()) {
                String key=x.ally()+"/"+x.enemy();
                if (!pairs.isEmpty() && !pairs.contains(key) && !pairs.contains(x.enemy()+"/"+x.ally())) continue;
                if (ids.contains(x.ally()) && ids.contains(x.enemy()) && existing.add(key))
                    add(m,x.ally(),x.enemy(),++seq,x.title(),JSON.writeValueAsString(x.steps()));
            }
            m.executeBatch();
        }
    }

    private static void add(PreparedStatement s, Object... fields) throws SQLException {
        for (int i = 0; i < fields.length; i++) s.setObject(i + 1, fields[i]);
        s.addBatch();
    }

    private static void insert(Connection db, Snapshot data) throws SQLException {
        try (var heroes = db.prepareStatement("INSERT INTO rm_hero VALUES (?,?,?,?,?,?)");
             var advice = db.prepareStatement("INSERT INTO rm_advice VALUES (?,?,?,?,?,?)");
             var matches = db.prepareStatement("INSERT INTO rm_matchup VALUES (?,?,?,?,?)")) {
            int seq = 0;
            for (Hero h : data.heroes()) {
                add(heroes,h.id(),seq++,h.roles(),h.name(),h.title(),JSON.writeValueAsString(h.aliases()));
                int rank = 0;
                for (Ban x : h.bans()) add(advice,h.id(),"ban",rank++,x.target(),x.why(),x.reply());
                rank = 0;
                for (Pick x : h.picks()) add(advice,h.id(),"pick",rank++,x.ours(),x.plan(),x.risk());
            }
            seq = 0;
            for (Match m : data.matches())
                add(matches,m.ally(),m.enemy(),seq++,m.title(),JSON.writeValueAsString(m.steps()));
            heroes.executeBatch();
            advice.executeBatch();
            matches.executeBatch();
        }
    }

    // 新库和升级共用写入路径。仅补缺失行，不修改已编辑的攻略或历史记录。
    private static void fillMissingGuides(Connection db, Snapshot seed, Snapshot current) throws SQLException {
        var existing = new HashMap<String, Hero>();
        if (current != null) for (Hero h : current.heroes()) existing.put(h.id(), h);
        try (var labels = db.prepareStatement("INSERT INTO rm_label VALUES (?,?)");
             var guides = db.prepareStatement("INSERT INTO rm_guide VALUES (?,?)");
             var builds = db.prepareStatement("INSERT INTO rm_build VALUES (?,?,?,?,?,?,?)")) {
            for (var e : seed.labels().entrySet()) {
                if (current == null || !current.labels().containsKey(e.getKey()))
                    add(labels, e.getKey(), e.getValue());
            }
            for (Hero h : seed.heroes()) {
                Hero old = existing.get(h.id());
                if (current != null && old == null) continue;
                if ((old == null || old.guide().isEmpty()) && !h.guide().isEmpty())
                    add(guides,h.id(),JSON.writeValueAsString(h.guide()));
                Build b = h.build();
                if (b != null && (old == null || old.build() == null)) add(builds,h.id(),JSON.writeValueAsString(b.levels()),
                    JSON.writeValueAsString(b.items()),b.rune(),b.secondary(),b.gearNote(),b.runeNote());
            }
            labels.executeBatch();
            guides.executeBatch();
            builds.executeBatch();
        }
    }

    private static List<String> strings(String value) {
        return value == null ? List.of() : List.of(JSON.readValue(value,String[].class));
    }

    static Snapshot read(Connection db) throws SQLException {
        var heroes = new LinkedHashMap<String,Hero>();
        var matches = new ArrayList<Match>();
        var labels = new LinkedHashMap<String,String>();
        try (var s = db.createStatement()) {
            try (var r = s.executeQuery("""
                SELECT h.*, g.tips_json, b.levels_json, b.items_json, b.rune,
                       b.secondary_rune, b.gear_note, b.rune_note
                FROM rm_hero h LEFT JOIN rm_guide g ON g.hero_id=h.id
                LEFT JOIN rm_build b ON b.hero_id=h.id ORDER BY h.seq_no
                """)) {
                while (r.next()) {
                    String id = r.getString("id");
                    Build build = r.getString("levels_json") == null ? null :
                        new Build(strings(r.getString("levels_json")),
                            List.of(JSON.readValue(r.getString("items_json"),Integer[].class)),
                            r.getString("rune"),r.getString("secondary_rune"),
                            r.getString("gear_note"),r.getString("rune_note"));
                    heroes.put(id,new Hero(id,r.getString("lane_codes"),r.getString("hero_name"),
                        r.getString("title"),strings(r.getString("aliases_json")),strings(r.getString("tips_json")),
                        new ArrayList<>(),new ArrayList<>(),build));
                }
            }
            try (var r = s.executeQuery("SELECT * FROM rm_advice ORDER BY hero_id,kind,seq_no")) {
                while (r.next()) {
                    Hero hero = heroes.get(r.getString("hero_id"));
                    String target = r.getString("opponent");
                    String reason = r.getString("reason_text"), reply = r.getString("response_text");
                    if ("ban".equals(r.getString("kind"))) hero.bans().add(new Ban(target,reason,reply));
                    else hero.picks().add(new Pick(target,reason,reply));
                }
            }
            try (var r = s.executeQuery("SELECT * FROM rm_matchup ORDER BY seq_no")) {
                while (r.next()) matches.add(new Match(r.getString("ally"),r.getString("enemy"),
                    r.getString("title"),strings(r.getString("steps_json"))));
            }
            try (var r = s.executeQuery("SELECT label_id,label_name FROM rm_label")) {
                while (r.next()) labels.put(r.getString(1),r.getString(2));
            }
        }
        return new Snapshot(List.copyOf(heroes.values()),matches,labels);
    }
}

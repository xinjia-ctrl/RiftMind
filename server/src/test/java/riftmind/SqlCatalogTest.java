package riftmind;

import java.sql.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class SqlCatalogTest {
    @Test
    public void roundTrip() throws Exception {
        var seed = Catalog.bundled();
        checkTopLaneUpgrade(seed);
        try (var db = DriverManager.getConnection("jdbc:sqlite::memory:"); var s = db.createStatement()) {
            s.execute("PRAGMA foreign_keys=ON");
            var broken = new Catalog.Snapshot(seed.heroes(),
                java.util.List.of(new Catalog.Match("missing","Gwen","test",java.util.List.of())),seed.labels());
            assertThrows(SQLException.class, () -> SqlCatalog.initialize(db,broken));
            try (var r = s.executeQuery("SELECT COUNT(*) FROM rm_hero")) {
                assertTrue(r.next());
                assertEquals(0,r.getInt(1));
            }
            SqlCatalog.initialize(db,seed);
            assertEquals(seed,SqlCatalog.read(db));
            for (var m : seed.matches()) {
                assertEquals(4,m.steps().size());
                assertTrue(seed.matches().stream().anyMatch(n ->
                    n.ally().equals(m.enemy()) && n.enemy().equals(m.ally())),m.title());
            }
            // 模拟旧库有自定义同方向稿件，序号非连续。
            s.executeUpdate("DELETE FROM rm_migration");
            s.executeUpdate("DELETE FROM rm_matchup WHERE seq_no > 36");
            assertEquals(1,s.executeUpdate("UPDATE rm_matchup SET seq_no=150,title='自定义对线' WHERE seq_no=36"));
            for (var hero : seed.heroes()) {
                assertEquals(6,hero.guide().size(),hero.id());
                assertEquals(18,hero.build().levels().size(),hero.id());
                assertEquals(4,hero.build().items().size(),hero.id());
                for (var item : hero.build().items())
                    assertTrue(seed.labels().containsKey(item.toString()),hero.id());
            }
            assertEquals(1,s.executeUpdate("DELETE FROM rm_guide WHERE hero_id='Ahri'"));
            assertEquals(1,s.executeUpdate("DELETE FROM rm_build WHERE hero_id='Ahri'"));
            assertEquals(1,s.executeUpdate("DELETE FROM rm_label WHERE label_id='3865'"));
            assertEquals(1,s.executeUpdate("UPDATE rm_build SET gear_note='自定义出装' WHERE hero_id='DrMundo'"));
            assertEquals(1,s.executeUpdate("UPDATE rm_advice SET reason_text='实测修改' WHERE hero_id='DrMundo' AND kind='ban' AND seq_no=0"));
            SqlCatalog.initialize(db,seed);
            var catalog = new Catalog(SqlCatalog.read(db));
            assertEquals("实测修改",catalog.hero("DrMundo").bans().get(0).why());
            assertEquals("自定义对线",catalog.matches("Gnar","Camille").get(0).title());
            assertEquals(1,catalog.matches("Camille","Gnar").size());
            assertEquals(seed.matches().size(),SqlCatalog.read(db).matches().size());
            assertEquals(1,s.executeUpdate("DELETE FROM rm_matchup WHERE ally='Camille' AND enemy='Gnar'"));
            var upgraded = SqlCatalog.read(db);
            SqlCatalog.initialize(db,seed);
            assertEquals(upgraded,SqlCatalog.read(db));
            assertEquals("云游图鉴",upgraded.labels().get("3865"));
            assertEquals("自定义出装",catalog.hero("DrMundo").build().gearNote());
            assertEquals(new Catalog(seed).hero("Ahri"),catalog.hero("Ahri"));
            assertEquals(173,catalog.search("",0,true).size());
            assertEquals(1,catalog.matches("Gwen","DrMundo").size());
        }
    }
    private static void checkTopLaneUpgrade(Catalog.Snapshot seed) throws Exception {
        try (var db=DriverManager.getConnection("jdbc:sqlite::memory:"); var s=db.createStatement()) {
            s.execute("PRAGMA foreign_keys=ON");
            SqlCatalog.initialize(db,seed);
            // 上一版已经迁移过，保留自定义顺序、手写建议和用户主动删掉的旧对局。
            s.executeUpdate("DELETE FROM rm_migration WHERE migration_id='top-lane-20261227'");
            s.executeUpdate("DELETE FROM rm_matchup WHERE (ally='Gnar' AND enemy IN ('Udyr','Camille'))");
            s.executeUpdate("UPDATE rm_matchup SET title='手写攻略' WHERE ally='Udyr' AND enemy='Gnar'");
            s.executeUpdate("DELETE FROM rm_advice WHERE hero_id='Gnar' AND opponent='Malphite'");
            s.executeUpdate("UPDATE rm_advice SET seq_no=9,reason_text='手写理由' WHERE hero_id='Gnar' AND kind='ban' AND opponent='Camille'");
            SqlCatalog.initialize(db,seed);
            var migrated=new Catalog(SqlCatalog.read(db));
            assertEquals("手写攻略",migrated.matches("Udyr","Gnar").get(0).title());
            assertEquals(1,migrated.matches("Gnar","Udyr").size());
            assertTrue(migrated.matches("Gnar","Camille").isEmpty());
            assertEquals("手写理由",migrated.hero("Gnar").bans().get(1).why());
            assertEquals("Malphite",migrated.hero("Gnar").bans().get(2).target());
            assertTrue(migrated.hero("Gnar").picks().stream().anyMatch(x->x.ours().equals("Malphite")));
            SqlCatalog.initialize(db,seed);
            assertEquals(migrated.snapshot(),SqlCatalog.read(db));
        }
    }

    @Test
    public void pooledTransactions() throws Exception {
        var pool=Jdbc.pool("test-catalog","jdbc:sqlite::memory:",null,null,1);
        try (pool) {
            try (var db=pool.getConnection(); var s=db.createStatement()) {
                s.execute("CREATE TABLE records (id INTEGER PRIMARY KEY)");
                Jdbc.transaction(db,()->s.executeUpdate("INSERT INTO records VALUES (1)"));
                assertThrows(SQLException.class,()->Jdbc.transaction(db,()->{
                    s.executeUpdate("INSERT INTO records VALUES (2)");
                    return s.executeUpdate("INSERT INTO records VALUES (1)");
                }));
                assertTrue(db.getAutoCommit());
                assertThrows(IllegalStateException.class,()->Jdbc.transaction(db,()->{
                    s.executeUpdate("INSERT INTO records VALUES (3)");
                    throw new IllegalStateException();
                }));
                assertTrue(db.getAutoCommit());
                db.setAutoCommit(false);
                s.executeUpdate("INSERT INTO records VALUES (4)");
                assertThrows(SQLException.class,()->Jdbc.transaction(db,()->null));
                // Returning an unfinished transaction must not leak it to the next borrower.
            }
            assertEquals(0,pool.getHikariPoolMXBean().getActiveConnections());
            try (var db=pool.getConnection(); var s=db.createStatement();
                 var rows=s.executeQuery("SELECT id FROM records")) {
                assertTrue(db.getAutoCommit());
                assertTrue(rows.next());
                assertEquals(1,rows.getInt(1));
                assertFalse(rows.next());
            }
        }
        assertTrue(pool.isClosed());
    }

    public static void main(String[] args) throws Exception {
        var tests=new SqlCatalogTest();
        tests.roundTrip();
        tests.pooledTransactions();
    }
}

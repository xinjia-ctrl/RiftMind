package riftmind;

import java.sql.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class SqlCatalogTest {
    @Test
    public void roundTrip() throws Exception {
        var seed = Catalog.bundled();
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
            assertEquals(1,s.executeUpdate("UPDATE rm_advice SET reason_text='实测修改' WHERE hero_id='DrMundo' AND kind='ban' AND seq_no=0"));
            SqlCatalog.initialize(db,seed);
            var catalog = new Catalog(SqlCatalog.read(db));
            assertEquals("实测修改",catalog.hero("DrMundo").bans().get(0).why());
            assertEquals(16,catalog.search("",0,true).size());
            assertEquals(1,catalog.matches("Gwen","DrMundo").size());
        }
    }
    public static void main(String[] args) throws Exception { new SqlCatalogTest().roundTrip(); }
}

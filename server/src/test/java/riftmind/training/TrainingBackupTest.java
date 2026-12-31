package riftmind.training;

import java.nio.file.Files;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

final class TrainingBackupTest {
    private static String snapshot(String id) {
        return "{\"rows\":[{\"id\":\""+id+"\"}],\"history\":[]}";
    }

    @Test void missingPrivateCredentialsNeverSelectGuestStorage() {
        var stores=new BackupStores("guest.sqlite");
        assertNotNull(stores.resolve(null,null));
        assertNull(stores.resolve("private.sqlite",null));
        assertNull(stores.resolve("",null));
        assertNull(new BackupStores("").resolve(null,null));
    }

    @org.junit.jupiter.api.io.TempDir java.nio.file.Path dir;

    @Test void concurrentEncryptedBackups() throws Exception {
        var vault = riftmind.access.TestVault.create();
        var pool = Executors.newFixedThreadPool(12);
        try {
            for (int db=0; db<4; db++) {
                String path = dir.resolve(db+".sqlite").toString();
                var legacy = db%2==0 ? null : new TrainingBackup(path).access("old","0",snapshot("legacy"));
                String version = "0";
                for (int round=0; round<5; round++) {
                    var start = new CyclicBarrier(12);
                    var tasks = new java.util.ArrayList<Callable<BackupStore.Snapshot>>();
                    String expected = version;
                    for (int i=0; i<12; i++) {
                        String payload = snapshot(round+"-"+i);
                        tasks.add(() -> {
                            start.await(10,TimeUnit.SECONDS);
                            return new TrainingBackup(path,vault).access("same",expected,payload);
                        });
                    }
                    BackupStore.Snapshot winner = null;
                    for (var result : pool.invokeAll(tasks,20,TimeUnit.SECONDS)) {
                        var saved = result.get();
                        if (saved==null) continue;
                        assertNull(winner);
                        winner = saved;
                    }
                    assertNotNull(winner);
                    assertNotEquals(expected,winner.version());
                    assertEquals(winner,new TrainingBackup(path,vault).access("same",null,null));
                    version = winner.version();
                }
                if (legacy!=null) assertEquals(legacy,new TrainingBackup(path,vault).access("old",null,null));
            }
        } finally { pool.shutdownNow(); }
    }

    @Test void roundTrip() throws Exception {
        var path = Files.createTempFile("training-", ".sqlite");
        var pool = Executors.newFixedThreadPool(2);
        try {
            var store = new TrainingBackup(path.toString());
            var first = store.access("a", "0", snapshot("first"));
            assertEquals(first, store.access("a", "0", snapshot("first")));
            assertNull(store.access("b", null, null).payload());
            var a = pool.submit(() -> store.access("a", first.version(), snapshot("second")));
            var b = pool.submit(() -> store.access("a", first.version(), snapshot("third")));
            var left = a.get();
            var right = b.get();
            assertTrue((left == null) != (right == null));
            var latest = new TrainingBackup(path.toString()).access("a", null, null);
            assertEquals(left == null ? right : left, latest);
            assertNull(store.access("a", first.version(), null));
            assertNull(store.access("a", latest.version(), null).payload());
            assertNull(store.access("a", "0", snapshot("first")));
        } finally {
            pool.shutdownNow();
            Files.deleteIfExists(path);
        }
    }

    @Test void migrateAndRollback() throws Exception {
        var path=Files.createTempFile("training-legacy-", ".sqlite");
        try (var db=java.sql.DriverManager.getConnection("jdbc:sqlite:"+path);
             var sql=db.createStatement()) {
            sql.execute("CREATE TABLE training_backup(account TEXT PRIMARY KEY,version TEXT NOT NULL,payload TEXT)");
            sql.execute("INSERT INTO training_backup VALUES('a','old','"+snapshot("legacy")+"')");
            var store=new TrainingBackup(path.toString());
            assertEquals(snapshot("legacy"),store.access("a",null,null).payload());
            var payload="""
                {"rows":[{"id":"b"},{"id":"a"}],"plan":{"start":8},"history":[{"start":4,"champion":"Gnar","role":"TOP","metric":"safe","results":[{},{},{}]}]}
                """.strip();
            var saved=store.access("a","old",payload);
            assertEquals(saved,store.access("a",null,null));
            assertEquals(saved,store.access("a","old",payload));
            assertEquals(saved,store.access("a","old","  "+payload));
            try (var result=sql.executeQuery("SELECT champion,metric FROM training_round WHERE account='a'")) {
                assertTrue(result.next());
                assertEquals("Gnar",result.getString(1));
                assertEquals("safe",result.getString(2));
            }
            sql.execute("CREATE TRIGGER prevent_insert BEFORE INSERT ON training_round BEGIN SELECT RAISE(ABORT,'test'); END");
            assertThrows(java.sql.SQLException.class,()->store.access("a",saved.version(),payload.replace("Gnar","Rumble")));
            assertEquals(saved,store.access("a",null,null));
            store.access("a",saved.version(),null);
            try (var result=sql.executeQuery("SELECT (SELECT count(*) FROM training_sample)+(SELECT count(*) FROM training_round)")) {
                assertTrue(result.next());
                assertEquals(0,result.getInt(1));
            }
        } finally {
            Files.deleteIfExists(path);
        }
    }

    @Test void localOnly() throws Exception {
        var path = Files.createTempFile("training-api-", ".sqlite");
        try {
            var api = new TrainingBackupController(new BackupStores(path.toString()));
            var request = new MockHttpServletRequest();
            request.setLocalPort(8098);
            request.setRemoteAddr("127.0.0.1");
            request.addHeader("Host","127.0.0.1:8098");
            request.addHeader("Origin","http://127.0.0.1:8098");
            var read = new BackupCommand("player#jp1",null,null,"read");
            assertEquals(403,assertThrows(ResponseStatusException.class,
                () -> api.backup(request,read)).getStatusCode().value());
            request.addHeader("X-RiftMind-Training","1");
            var invalid = new BackupCommand("player#jp1","0","{}","save");
            assertEquals(400,assertThrows(ResponseStatusException.class,
                () -> api.backup(request,invalid)).getStatusCode().value());
            var duplicate = new BackupCommand("player#jp1","0",
                "{\"rows\":[{\"id\":\"one\"},{\"id\":\"one\"}],\"history\":[]}","save");
            assertEquals(400,assertThrows(ResponseStatusException.class,
                () -> api.backup(request,duplicate)).getStatusCode().value());
            var save = new BackupCommand(" Player#JP1 ","0",
                "{\"rows\":[],\"history\":[]}","save");
            var result = api.backup(request,save).getBody();
            assertNotNull(result);
            assertEquals(result,api.backup(request,read).getBody());
            var stale = new BackupCommand("player#jp1","0",null,"delete");
            assertEquals(409,assertThrows(ResponseStatusException.class,
                () -> api.backup(request,stale)).getStatusCode().value());
            request.setRemoteAddr("192.0.2.10");
            assertEquals(403,assertThrows(ResponseStatusException.class,
                () -> api.backup(request,read)).getStatusCode().value());
        } finally {
            Files.deleteIfExists(path);
        }
    }

    public static void main(String[] args) throws Exception {
        new TrainingBackupTest().roundTrip();
        new TrainingBackupTest().localOnly();
        new TrainingBackupTest().migrateAndRollback();
    }
}

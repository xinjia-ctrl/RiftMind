package riftmind.access;

import java.nio.file.Path;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static riftmind.access.DailyQuota.Provider.*;

class ProtectionTest {
    @TempDir Path dir;
    final String password=UUID.randomUUID().toString(), invite=UUID.randomUUID().toString();
    AccountStore store;
    AccountStore.User alice;

    @BeforeEach void create() throws Exception {
        store=new AccountStore(new MockEnvironment().withProperty("RIFTMIND_ACCOUNTS_DIR",dir.toString())
            .withProperty("RIFTMIND_SIGNUP_CODE",invite));
        alice=store.register("alice",password,invite);
    }

    @Test void migrateOldRecordsAndRejectWrongContext() throws Exception {
        String original="{\"rm.saved\":\"old-secret\"}";
        try(var db=DriverManager.getConnection(store.url());var s=db.createStatement()){
            s.execute("UPDATE users SET workspace='"+original+"',revision=7");
        }
        String url="jdbc:sqlite:"+store.backup(alice);
        try(var db=DriverManager.getConnection(url);var s=db.createStatement()){
            s.execute("CREATE TABLE training_backup(account TEXT PRIMARY KEY,version TEXT NOT NULL,payload TEXT)");
            s.execute("INSERT INTO training_backup VALUES('player#jp1','rev','{\"rows\":[],\"history\":[] }')");
            s.execute("INSERT INTO training_backup VALUES('empty','old',NULL)");
        }
        try(var db=DriverManager.getConnection(url);var s=db.createStatement()){
            s.execute("CREATE TABLE training_sample(account TEXT NOT NULL REFERENCES training_backup(account) ON DELETE CASCADE,match_id TEXT,ordinal INTEGER,data TEXT)");
            s.execute("INSERT INTO training_sample VALUES('player#jp1','game',0,'{\"id\":\"private-match\"}')");
            s.execute("CREATE TRIGGER stop_migration BEFORE DELETE ON training_backup BEGIN SELECT RAISE(ABORT,'test'); END");
        }
        assertThrows(SQLException.class,()->store.login("alice",password));
        try(var db=DriverManager.getConnection(url);var s=db.createStatement()){
            try(var r=s.executeQuery("SELECT count(*) FROM training_sample WHERE account='player#jp1'")) {
                assertTrue(r.next());
                assertEquals(1,r.getInt(1));
            }
            s.execute("DROP TRIGGER stop_migration");
        }
        var user=store.login("alice",password);
        assertEquals(new AccountStore.State(7,original),store.read(user));
        assertTrue(store.save(user,new AccountStore.State(7,original)));
        try(var db=DriverManager.getConnection(store.url());var s=db.createStatement();
            var r=s.executeQuery("SELECT workspace FROM users")){
            assertTrue(r.next());
            var data=r.getString(1);
            assertFalse(data.contains("old-secret"));
            assertThrows(IllegalStateException.class,()->user.vault().open("workspace/7",data));
            assertThrows(IllegalStateException.class,()->user.vault().open("workspace/8",data.substring(0,data.length()-4)));
            assertNotEquals(data,user.vault().seal("workspace/8",original));
        }
        var again=store.login("alice",password);
        try(var db=DriverManager.getConnection(url);var s=db.createStatement();
            var r=s.executeQuery("SELECT account,payload FROM training_backup WHERE version='rev'")){
            assertTrue(r.next());
            String key=again.vault().index("player#jp1");
            assertEquals(key,r.getString(1));
            assertFalse(r.getString(2).contains("history"));
            assertTrue(again.vault().open("backup/"+key+"/rev",r.getString(2)).contains("private-match"));
        }
        try(var db=DriverManager.getConnection(url);var s=db.createStatement();
            var r=s.executeQuery("SELECT count(*) FROM training_sample")){
            assertTrue(r.next());
            assertEquals(0,r.getInt(1));
        }
    }

    @Test void workspaceAndQuotaShareOneDatabaseUnderContention() throws Exception {
        var clock=Clock.fixed(Instant.EPOCH,ZoneOffset.UTC);
        var quota=new DailyQuota(store.url(),73,0,clock);
        var pool=Executors.newFixedThreadPool(12);
        int granted=0;
        try {
            for (int round=0; round<20; round++) {
                var start=new CyclicBarrier(12);
                var tasks=new ArrayList<Callable<Boolean>>();
                for (int i=0; i<6; i++) {
                    var state=new AccountStore.State(round,"{\"rm.test\":\""+round+"-"+i+"\"}");
                    tasks.add(()->{
                        start.await(10,TimeUnit.SECONDS);
                        if (!store.save(alice,state)) return false;
                        assertEquals(new AccountStore.State(state.version()+1,state.data()),store.read(alice));
                        return true;
                    });
                    tasks.add(()->{
                        start.await(10,TimeUnit.SECONDS);
                        try(var scope=DailyQuota.bind(alice.id())) { return quota.reserve(RIOT); }
                    });
                }
                var results=pool.invokeAll(tasks,20,TimeUnit.SECONDS);
                int saved=0;
                for(int i=0;i<results.size();i+=2) {
                    if(results.get(i).get()) saved++;
                    if(results.get(i+1).get()) granted++;
                }
                assertEquals(1,saved);
                var status=quota.status(alice.id());
                assertEquals(round+1,status.version());
                assertEquals(Math.min(73,(round+1)*6),granted);
                assertEquals(granted,status.riotUsed());
            }
        } finally { pool.shutdownNow(); }
    }

    @Test void atomicLimitsAcrossWorkersAndDays() throws Exception {
        var bob=store.register("bob",password,invite);
        var clock=Clock.fixed(Instant.parse("2026-12-28T23:59:59Z"),ZoneOffset.UTC);
        var quota=new DailyQuota(store.url(),1,3,clock);
        assertFalse(quota.reserve(RIOT));
        var pool=Executors.newFixedThreadPool(5);
        try {
            var tasks=Collections.<Callable<Boolean>>nCopies(10,()->{
                try(var scope=DailyQuota.bind(alice.id())) {return quota.reserve(DEEPSEEK);}
            });
            int granted=0;
            for(var result:pool.invokeAll(tasks)) if(result.get()) granted++;
            assertEquals(3,granted);
        } finally {pool.shutdownNow();}
        assertEquals(3,quota.status(alice.id()).deepseekUsed());
        try(var outer=DailyQuota.bind(bob.id())){
            assertTrue(quota.reserve(DEEPSEEK));
            try(var inner=DailyQuota.bind(alice.id())){
                assertTrue(quota.reserve(RIOT));
                assertFalse(new DailyQuota(store.url(),1,3,clock).reserve(RIOT));
                assertTrue(new DailyQuota(store.url(),1,3,Clock.offset(clock,Duration.ofSeconds(1))).reserve(RIOT));
            }
            assertEquals(bob.id(),DailyQuota.owner());
            assertFalse(new DailyQuota(store.url(),0,0,clock).reserve(DEEPSEEK));
        }
        assertNull(DailyQuota.owner());
    }
}

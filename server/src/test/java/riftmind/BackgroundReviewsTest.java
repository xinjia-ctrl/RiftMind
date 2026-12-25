package riftmind;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import riftmind.RiotHistory.*;

public class BackgroundReviewsTest {
    private static final Query QUERY=new Query("Test#JP1",0);
    private static final Game GAME=new Game("JP1_7",1000,1101,400,"XinZhao","Amumu","JUNGLE",
        false,3,2,2,117,1,6,11,Map.of(1,new Pick("XinZhao",100),6,new Pick("Amumu",200)));
    private static class Fake extends RiotHistory {
        int calls, timelines, error;
        Fake(){ super((Transport)null); }
        @Override public ResponseEntity<?> history(Query q) {
            calls++;
            if (error!=0) return ResponseEntity.status(error).header("Retry-After","240").build();
            return ResponseEntity.ok(Map.of("games",List.of(GAME),"skipped",0));
        }
        @Override public ResponseEntity<?> review(ReviewQuery q) {
            timelines++;
            return ResponseEntity.ok(new MatchReview(
                List.of(new MatchReview.Point(600,3630,66,64,-390,1),new MatchReview.Point(900,5165,91,84,-1146,-24)),
                List.of(683,785),List.of(new MatchReview.Event(683,"DEATH",6,200,List.of(),100,200),
                new MatchReview.Event(785,"DEATH",6,200,List.of(),0,0),
                new MatchReview.Event(820,"DRAGON",6,0,List.of(),null,null))));
        }
    }
    private static final ReviewCoach COACH=new ReviewCoach(null,null,null) {
        @Override public ResponseEntity<Result> review(Summary s) {
            var doc=new Knowledge.Doc("a","打法","XinZhao",null,"示例","提示");
            return ResponseEntity.ok(new Result("规则","test",List.of("打法"),new Advice("练习","动作",doc,"keyword")));
        }
    };
    @Test public void lifecycle(@TempDir Path dir) throws Exception {
        var now=new AtomicLong(1000);
        var riot=new Fake();
        Path file=dir.resolve("status.json");
        var service=new BackgroundReviews(riot,COACH,file,now::get);
        service.tick();
        assertEquals(0,riot.calls);
        var mvc=MockMvcBuilders.standaloneSetup(service).build();
        String body="{\"riotId\":\"Test#JP1\",\"queue\":0}";
        mvc.perform(post("/api/v1/background/start").contentType("application/json").content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state.enabled").value(true));
        service.tick();
        service.start(QUERY);
        service.tick();
        assertEquals(1,riot.calls);
        assertThrows(ResponseStatusException.class,()->service.start(new Query("Other#123",0)));
        var restored=new BackgroundReviews(riot,COACH,file,now::get);
        var report=restored.status().getBody().state().reports().get(0);
        assertEquals(756,report.stats().drop());
        assertEquals(-25,report.stats().csChange());
        assertEquals(1,report.stats().enemyObjectives());
        assertEquals(2,report.stats().windowDeaths());
        assertEquals("Amumu",report.game().roster().get(6).champion());
        assertFalse(Files.readString(file).contains("puuid"));
        now.addAndGet(180000);
        restored.tick();
        assertEquals(2,riot.calls);
        assertEquals(1,riot.timelines);
        restored.pause(QUERY);
        now.addAndGet(180000);
        new BackgroundReviews(riot,COACH,file,now::get).tick();
        assertEquals(2,riot.calls);
        restored.start(QUERY);
        riot.error=429;
        restored.tick();
        assertEquals(now.get()+240000,restored.status().getBody().state().next());
        now.addAndGet(240000);
        riot.error=502;
        restored.tick();
        assertEquals(now.get()+60000,restored.status().getBody().state().next());
        now.addAndGet(60000);
        riot.error=503;
        restored.tick();
        assertFalse(restored.status().getBody().state().enabled());
        restored.clear(QUERY);
        assertFalse(Files.exists(file));
    }
    @Test public void cancel(@TempDir Path dir) throws Exception {
        var entered=new CountDownLatch(1);
        var resume=new CountDownLatch(1);
        var fake=new Fake(){
            @Override public ResponseEntity<?> review(ReviewQuery q) {
                entered.countDown();
                try { resume.await(5,TimeUnit.SECONDS); } catch (InterruptedException e) { throw new AssertionError(e); }
                return super.review(q);
            }
        };
        var file=dir.resolve("race.json");
        var service=new BackgroundReviews(fake,COACH,file,System::currentTimeMillis);
        service.start(QUERY);
        var worker=new Thread(service::tick);
        worker.start();
        assertTrue(entered.await(3,TimeUnit.SECONDS));
        service.tick();
        assertEquals(1,fake.calls);
        service.clear(QUERY);
        resume.countDown();
        worker.join(3000);
        assertFalse(worker.isAlive());
        assertFalse(Files.exists(file));
        assertTrue(service.status().getBody().state().reports().isEmpty());
    }
    public static void main(String[] args) throws Exception {
        var dir=Files.createTempDirectory("rm-sync");
        var t=new BackgroundReviewsTest();
        t.lifecycle(dir);
        t.cancel(dir);
        Files.delete(dir);
    }
}

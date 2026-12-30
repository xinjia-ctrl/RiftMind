package riftmind;

import riftmind.knowledge.Doc;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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
        Fake(){ super((RiotClient.Transport)null); }
        @Override public Feed history(Query q) {
            calls++;
            if (error!=0) throw new RiotClient.Failure(error,"测试",240);
            return new Feed(List.of(GAME),0,"test");
        }
        @Override public MatchReview review(ReviewQuery q) {
            timelines++;
            return new MatchReview(
                List.of(new MatchReview.Point(600,3630,66,64,-390,1),new MatchReview.Point(900,5165,91,84,-1146,-24)),
                List.of(683,785),List.of(new MatchReview.Event(683,"DEATH",6,200,List.of(),100,200),
                new MatchReview.Event(785,"DEATH",6,200,List.of(),0,0),
                new MatchReview.Event(820,"DRAGON",6,0,List.of(),null,null)));
        }
    }
    private static final ReviewCoach COACH=new ReviewCoach(null,null) {
        @Override public Result review(Summary s) {
            var doc=new Doc("a","打法","XinZhao",null,"示例","提示");
            return new Result("规则","test",List.of("打法"),new Advice("练习","动作",doc,"keyword"));
        }
    };
    @Test public void lifecycle(@TempDir Path dir) throws Exception {
        var now=new AtomicLong(1000);
        var riot=new Fake();
        Path file=dir.resolve("status.json");
        var service=new BackgroundReviews(riot,COACH,new BackgroundReviewStore(file),now::get);
        service.tick();
        assertEquals(0,riot.calls);
        var mvc=MockMvcBuilders.standaloneSetup(new BackgroundReviewsController(service)).build();
        String body="{\"riotId\":\"Test#JP1\",\"queue\":0}";
        mvc.perform(post("/api/v1/background/start").contentType("application/json").content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state.enabled").value(true));
        service.tick();
        service.start(QUERY);
        service.tick();
        assertEquals(1,riot.calls);
        assertThrows(ResponseStatusException.class,()->service.start(new Query("Other#123",0)));
        var restored=new BackgroundReviews(riot,COACH,new BackgroundReviewStore(file),now::get);
        var report=restored.status().state().reports().get(0);
        assertEquals(756,report.stats().drop());
        assertEquals(new MatchReplayTest.Counts(1,1,1,1,0),MatchReplayTest.replay(file));
        var snapshots=Files.createDirectory(dir.resolve("snapshots"));
        Files.copy(file,snapshots.resolve("a.json"));
        Files.copy(file,snapshots.resolve("b.json"));
        assertEquals(new MatchReplayTest.Counts(2,1,1,1,0),MatchReplayTest.replay(snapshots));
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
        new BackgroundReviews(riot,COACH,new BackgroundReviewStore(file),now::get).tick();
        assertEquals(2,riot.calls);
        restored.start(QUERY);
        riot.error=429;
        restored.tick();
        assertEquals(now.get()+240000,restored.status().state().next());
        now.addAndGet(240000);
        riot.error=502;
        restored.tick();
        assertEquals(now.get()+60000,restored.status().state().next());
        now.addAndGet(60000);
        riot.error=503;
        restored.tick();
        assertFalse(restored.status().state().enabled());
        restored.clear(QUERY);
        assertFalse(Files.exists(file));
    }
    @Test public void cancel(@TempDir Path dir) throws Exception {
        var entered=new CountDownLatch(1);
        var resume=new CountDownLatch(1);
        var fake=new Fake(){
            @Override public MatchReview review(ReviewQuery q) {
                entered.countDown();
                try { resume.await(5,TimeUnit.SECONDS); } catch (InterruptedException e) { throw new AssertionError(e); }
                return super.review(q);
            }
        };
        var file=dir.resolve("race.json");
        var service=new BackgroundReviews(fake,COACH,new BackgroundReviewStore(file),System::currentTimeMillis);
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
        assertTrue(service.status().state().reports().isEmpty());
    }
    @Test public void shutdownAndRecovery(@TempDir Path dir) throws Exception {
        var file=dir.resolve("recover.json");
        var store=new BackgroundReviewStore(file);
        var riot=new Fake();
        Files.writeString(file,"invalid");
        var service=new BackgroundReviews(riot,COACH,store,()->1000);
        assertThrows(ResponseStatusException.class,()->service.start(QUERY));
        assertEquals("invalid",Files.readString(file));
        service.clear(QUERY);
        service.start(QUERY);
        new BackgroundReviewWorker(service).destroy();
        service.tick();
        assertEquals(0,riot.calls);
        var resumed=new BackgroundReviews(riot,COACH,store,()->1000);
        resumed.tick();
        assertEquals(1,riot.calls);
        resumed.clear(QUERY);
    }

    public static void main(String[] args) throws Exception {
        var dir=Files.createTempDirectory("rm-sync");
        var t=new BackgroundReviewsTest();
        t.lifecycle(dir);
        t.cancel(dir);
        t.shutdownAndRecovery(dir);
        Files.delete(dir);
    }
}

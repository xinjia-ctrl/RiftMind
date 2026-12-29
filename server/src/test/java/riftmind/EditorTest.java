package riftmind;

import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.web.server.ResponseStatusException;
import riftmind.Catalog.*;
import riftmind.Editor.*;
import riftmind.GuideReview.*;

public class EditorTest {
    @Test public void edits() throws Exception {
        workflow();
        try(var db=DriverManager.getConnection("jdbc:sqlite::memory:")) {
            SqlCatalog.initialize(db,Catalog.bundled());
            History.initialize(db);
            String id="DrMundo";
            var old=Editor.page(SqlCatalog.read(db),id);
            var build=old.build();
            var next=new Build(build.levels(),build.items(),build.rune(),build.secondary(),"新出装",build.runeNote());
            var matches=new ArrayList<>(old.matches());
            matches.add(new Match(id,"Ahri","测试",List.of("一","二","三","四")));
            var page=new Page(old.guide(),next,List.of(new Ban("Gwen","测试","应对")),old.picks(),matches);
            var change=new Change(old,page);
            try (var s=db.createStatement()) {
                s.execute("CREATE TRIGGER fail BEFORE INSERT ON rm_matchup BEGIN SELECT RAISE(ABORT,'test'); END");
                assertThrows(SQLException.class,()->Editor.write(db,id,change));
                assertEquals(old,Editor.page(SqlCatalog.read(db),id));
                s.execute("DROP TRIGGER fail");
            }
            assertEquals(page,Editor.write(db,id,change));
            assertEquals(409,assertThrows(ResponseStatusException.class,()->Editor.write(db,id,change)).getStatusCode().value());
            var invalid=new Page(page.guide(),next,List.of(new Ban(id,"错误","错误")),page.picks(),matches);
            assertEquals(400,assertThrows(ResponseStatusException.class,()->Editor.write(db,id,new Change(page,invalid))).getStatusCode().value());
            assertEquals(page,Editor.page(SqlCatalog.read(db),id));
            assertEquals(2,History.read(db,id,Long.MAX_VALUE,20).size());
            assertEquals(page,Editor.write(db,id,new Change(page,page)));
            assertEquals(2,History.read(db,id,Long.MAX_VALUE,20).size());
            assertEquals(404,assertThrows(ResponseStatusException.class,()->Editor.write(db,id,new Change(page,null),9)).getStatusCode().value());
            assertEquals(old,Editor.write(db,id,new Change(page,null),1));
            assertEquals(1,History.read(db,id,Long.MAX_VALUE,1).get(0).restoredFrom());
            assertEquals(page,Editor.write(db,id,new Change(old,null),2));
            assertEquals(2,History.read(db,id,3,20).size());
            assertTrue(History.read(db,"Gwen",Long.MAX_VALUE,20).isEmpty());
            try(var s=db.createStatement()){
                s.execute("CREATE TRIGGER history_fail BEFORE INSERT ON rm_history BEGIN SELECT RAISE(ABORT,'test'); END");
                assertThrows(SQLException.class,()->Editor.write(db,id,new Change(page,null),1));
                assertEquals(page,Editor.page(SqlCatalog.read(db),id));
            }
            System.out.println("保存、回滚、并发冲突与非法对位测试通过");
        }
    }
    private static void workflow() throws Exception {
        try(var db=DriverManager.getConnection("jdbc:sqlite::memory:");var sql=db.createStatement()) {
            var data=Catalog.bundled();
            SqlCatalog.initialize(db,data);
            History.initialize(db);
            String id="Gnar",patch=Knowledge.PATCH;
            var before=GuideReview.board(db);
            assertEquals(data.heroes().size(),before.coverage().size());
            assertEquals(data.matches().size(),before.coverage().stream().mapToInt(Coverage::matches).sum());
            assertTrue(before.coverage().stream().noneMatch(Coverage::verified));
            var old=Editor.page(SqlCatalog.read(db),id);
            var guide=new ArrayList<>(old.guide());
            guide.set(1,"测试修改对线思路");
            var next=new Page(guide,old.build(),old.bans(),old.picks(),old.matches());
            var change=new Change(old,next);
            var matches=new ArrayList<>(old.matches());
            var m=matches.get(0);
            matches.set(0,new Match(id,m.enemy(),m.title(),List.of("开局","三级","六级"," 开局 ")));
            var invalid=new Page(guide,old.build(),old.bans(),old.picks(),matches);
            for(var bad:List.of(new Submission(id,patch," ",change,0L),
                    new Submission(id,"过期","记录",change,0L),
                    new Submission(id,patch,"记录",new Change(old,invalid),0L)))
                assertThrows(ResponseStatusException.class,()->GuideReview.submit(db,bad));
            var input=new Submission(id,patch,"训练记录",change,0L);
            var ticket=GuideReview.submit(db,input).ticket();
            var concurrent=GuideReview.submit(db,input).ticket();
            assertEquals(2,GuideReview.board(db).queue().size());
            assertEquals(old,Editor.page(SqlCatalog.read(db),id));
            var ok=new Decision(true,"实测通过");
            var back=new Decision(false,"请补充依据");
            assertThrows(ResponseStatusException.class,()->GuideReview.decide(db,ticket.key(),new Decision(true," ")));
            sql.execute("CREATE TRIGGER fail_review BEFORE UPDATE ON rm_guide_review BEGIN SELECT RAISE(ABORT,'test'); END");
            assertTrue(db.getAutoCommit());
            assertThrows(SQLException.class,()->GuideReview.decide(db,ticket.key(),ok));
            assertEquals(old,Editor.page(SqlCatalog.read(db),id));
            assertTrue(History.read(db,id,Long.MAX_VALUE,20).isEmpty());
            sql.execute("DROP TRIGGER fail_review");
            assertEquals(2,GuideReview.decide(db,ticket.key(),ok).revision());
            assertEquals(next,Editor.page(SqlCatalog.read(db),id));
            for(var key:List.of(ticket.key(),concurrent.key()))
                assertEquals(409,assertThrows(ResponseStatusException.class,()->GuideReview.decide(db,key,ok)).getStatusCode().value());
            assertEquals("RETURNED",GuideReview.decide(db,concurrent.key(),back).state());
            assertTrue(GuideReview.board(db).queue().isEmpty());
            assertEquals(List.of(id),GuideReview.board(db).coverage().stream().filter(Coverage::verified).map(Coverage::hero).toList());
            var same=new Submission(id,patch,"补丁复核",new Change(next,next),0L);
            var outdated=GuideReview.submit(db,same);
            sql.execute("UPDATE rm_guide_review SET patch_id='old'");
            assertTrue(db.getAutoCommit());
            assertTrue(GuideReview.board(db).coverage().stream().noneMatch(Coverage::verified));
            assertThrows(ResponseStatusException.class,()->GuideReview.decide(db,outdated.ticket().key(),ok));
            GuideReview.decide(db,outdated.ticket().key(),back);
            assertEquals(2,GuideReview.decide(db,GuideReview.submit(db,same).ticket().key(),ok).revision());
            assertTrue(GuideReview.board(db).coverage().stream().anyMatch(Coverage::verified));
            var restore=GuideReview.submit(db,new Submission(id,patch,"恢复原稿",new Change(next,null),1L));
            assertEquals(old,restore.change().draft());
            assertEquals(next,Editor.page(SqlCatalog.read(db),id));
            assertEquals(3,GuideReview.decide(db,restore.ticket().key(),ok).revision());
            assertEquals(old,Editor.page(SqlCatalog.read(db),id));

            var json=tools.jackson.databind.json.JsonMapper.builder().build();
            var pair=new Pair(id,"Udyr");
            var revision=new Revision("16.1.1",patch,m,List.of("Gnar · hp 100 → 90"));
            var mockRevision=new DeepSeek(null,null,request->{
                assertTrue(request.contains("旧版") && request.contains("hp 100") && request.contains(m.enemy()));
                var content=json.writeValueAsString(Map.of("title","修订","steps",List.of("一","二","三","四")));
                return new DeepSeek.Reply(200,json.writeValueAsString(Map.of("choices",List.of(Map.of("message",Map.of("content",content))))));
            });
            var catalog=new Catalog(data);
            var result=GuideReview.revise(catalog,mockRevision,revision);
            assertEquals(m.enemy(),result.enemy());
            assertEquals("修订",result.title());
            assertEquals(old,Editor.page(SqlCatalog.read(db),id));
            for (var invalidRevision:List.of(new Revision(patch,patch,m,revision.evidence()),
                    new Revision("16.1.1","99.1.1",m,revision.evidence()),
                    new Revision("16.1.1",patch,result,revision.evidence()),
                    new Revision("16.1.1",patch,m,List.of())))
                assertThrows(ResponseStatusException.class,()->GuideReview.revise(catalog,null,invalidRevision));
            for(var steps:List.of(List.of("一","二","三","四"),List.of("一","二","三","三"),List.of("一"))) {
                var answer=json.writeValueAsString(Map.of("title","模拟","steps",steps,"ally","Vi"));
                var body=json.writeValueAsString(Map.of("choices",List.of(Map.of("message",Map.of("content",answer)))));
                var mock=new DeepSeek(null,null,request->new DeepSeek.Reply(200,body));
                if(new HashSet<>(steps).size()==4)
                    assertEquals(new Match(id,"Udyr","模拟",steps),GuideReview.generate(new Catalog(data),mock,pair));
                else assertThrows(ResponseStatusException.class,()->GuideReview.generate(new Catalog(data),mock,pair));
            }
            System.out.println("送审、发布回滚、版本复核、退回、恢复与模拟起草测试通过");
        }
    }
    public static void main(String[] args) throws Exception {new EditorTest().edits();}
}

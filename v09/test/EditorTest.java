package riftmind;

import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.web.server.ResponseStatusException;
import riftmind.Catalog.*;
import riftmind.Editor.*;

public class EditorTest {
    @Test public void edits() throws Exception {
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
    public static void main(String[] args) throws Exception {new EditorTest().edits();}
}

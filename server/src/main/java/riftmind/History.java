package riftmind;

import java.sql.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import tools.jackson.databind.json.JsonMapper;
import riftmind.Editor.Page;

@RestController
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="RIFTMIND_DB_URL")
public class History {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    record Revision(long version, long savedAt, long restoredFrom, Page page) {}

    static Connection open() throws SQLException {
        return DriverManager.getConnection(System.getenv("RIFTMIND_DB_URL"),
            System.getenv("RIFTMIND_DB_USER"),System.getenv("RIFTMIND_DB_PASSWORD"));
    }

    public History() throws SQLException {
        try (var db=open()) { initialize(db); }
    }

    static void initialize(Connection db) throws SQLException {
        GuideReview.initialize(db);
        try (var statement=db.createStatement()) {
            statement.execute("""
                CREATE TABLE IF NOT EXISTS rm_history (
                    hero_id VARCHAR(48) NOT NULL,
                    revision_no BIGINT NOT NULL,
                    saved_at BIGINT NOT NULL,
                    restored_from BIGINT NOT NULL,
                    page_json LONGTEXT NOT NULL,
                    PRIMARY KEY(hero_id,revision_no)
                )
                """);
        }
    }

    @GetMapping("/api/editor/{id}/history")
    public List<Revision> list(@PathVariable("id") String id,
            @RequestParam(value="before",defaultValue="9223372036854775807") long before) throws SQLException {
        try (var db=open()) { return read(db,id,before,20); }
    }

    static List<Revision> read(Connection db,String id,long before,int limit) throws SQLException {
        var result=new ArrayList<Revision>();
        try(var q=db.prepareStatement("""
            SELECT revision_no,saved_at,restored_from,page_json FROM rm_history
            WHERE hero_id=? AND revision_no<? ORDER BY revision_no DESC LIMIT ?
            """)) {
            q.setString(1,id);
            q.setLong(2,before);
            q.setInt(3,limit);
            try(var r=q.executeQuery()) {
                while(r.next())result.add(new Revision(r.getLong(1),r.getLong(2),r.getLong(3),
                    JSON.readValue(r.getString(4),Page.class)));
            }
        }
        return result;
    }

    static Page lookup(Connection db,String id,long version) throws SQLException {
        if(version<=0 || version==Long.MAX_VALUE)throw new ResponseStatusException(BAD_REQUEST);
        var rows=read(db,id,version+1,1);
        if(rows.isEmpty() || rows.get(0).version()!=version)throw new ResponseStatusException(NOT_FOUND);
        return rows.get(0).page();
    }

    // 在编辑事务内同时保存首次基线、外部修改和本次最终状态。
    static void append(Connection db,String id,Page old,Page next,long from) throws SQLException {
        if(old.equals(next))return;
        var latest=read(db,id,Long.MAX_VALUE,1);
        long version=latest.isEmpty()?0:latest.get(0).version();
        if(version==0 || !latest.get(0).page().equals(old))insert(db,id,++version,old,0);
        insert(db,id,version+1,next,from);
    }

    private static void insert(Connection db,String id,long version,Page page,long from) throws SQLException {
        try(var q=db.prepareStatement("INSERT INTO rm_history (hero_id,revision_no,saved_at,restored_from,page_json) VALUES (?,?,?,?,?)")) {
            q.setString(1,id);
            q.setLong(2,version);
            q.setLong(3,System.currentTimeMillis());
            q.setLong(4,from);
            q.setString(5,JSON.writeValueAsString(page));
            q.executeUpdate();
        }
    }
}

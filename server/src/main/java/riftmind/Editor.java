package riftmind;

import java.sql.*;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import tools.jackson.databind.json.JsonMapper;
import riftmind.Catalog.*;

@RestController
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="RIFTMIND_DB_URL")
public class Editor {
    public record Page(List<String> guide, Build build, List<Ban> bans, List<Pick> picks, List<Match> matches) {}
    public record Change(Page original, Page draft) {}
    private static final JsonMapper json = JsonMapper.builder().build();

    @PutMapping(value="/api/editor/{id}", consumes="application/json")
    public Page save(@PathVariable("id") String id, @RequestBody Change change, HttpServletRequest req,
            @RequestParam(value="restore",defaultValue="0") long restore) throws SQLException {
        String host = "127.0.0.1:"+req.getLocalPort();
        if (!host.equals(req.getHeader("Host")) || !("http://"+host).equals(req.getHeader("Origin"))
                || !"1".equals(req.getHeader("X-RiftMind-Edit")))
            throw new ResponseStatusException(FORBIDDEN);
        try (Connection db = History.open()) {
            return write(db,id,change,restore);
        }
    }

    static Page page(Snapshot data, String id) {
        Catalog c = new Catalog(data);
        Hero h = c.hero(id);
        return new Page(h.guide(), h.build(), h.bans(), h.picks(), c.matches(id,""));
    }

    private static void check(boolean ok) {
        if (!ok) throw new ResponseStatusException(BAD_REQUEST);
    }
    private static void text(String... fields) {
        for (String s : fields) check(s!=null && !s.isBlank() && s.length()<=1500);
    }
    private static void validate(Snapshot data, String id, Page before, Page p) {
        check(p!=null && p.bans()!=null && !p.bans().isEmpty() && p.picks()!=null && !p.picks().isEmpty());
        var others = new HashSet<String>();
        for (Hero h : data.heroes()) if (!h.id().equals(id)) others.add(h.id());
        var seen = new HashSet<String>();
        for (Ban b : p.bans()) {
            check(b!=null && others.contains(b.target()) && seen.add(b.target()));
            text(b.why(),b.reply());
        }
        seen.clear();
        for (Pick b : p.picks()) {
            check(b!=null && others.contains(b.ours()) && seen.add(b.ours()));
            text(b.plan(),b.risk());
        }
        check(p.guide()!=null && p.matches()!=null);
        if (p.build()==null) check(before.build()==null && p.guide().isEmpty());
        else {
            Build b = p.build();
            check(p.guide().size()==6 && b.items()!=null && b.items().size()==4 && b.levels()!=null && b.levels().size()==18);
            p.guide().forEach(s -> text(s));
            text(b.rune(),b.secondary(),b.gearNote(),b.runeNote());
            check(b.rune().length()<=80 && b.secondary().length()<=80);
            for (Integer item : b.items()) check(item!=null && item>0 && (item<8000 || item==8020) && data.labels().containsKey(item.toString()));
            for (String key : b.levels()) check(key!=null && key.matches("[QWER]"));
        }
        seen.clear();
        for (Match m : p.matches()) {
            check(m!=null && id.equals(m.ally()) && others.contains(m.enemy()) && seen.add(m.enemy()));
            text(m.title());
            check(m.title().length()<=255 && m.steps()!=null && m.steps().size()==4);
            m.steps().forEach(s -> text(s));
        }
        for (Match m : before.matches()) check(seen.contains(m.enemy()));
    }

    private static void execute(Connection db, String sql, Object... values) throws SQLException {
        try (var s=db.prepareStatement(sql)) {
            for (int i=0;i<values.length;i++) s.setObject(i+1,values[i]);
            s.executeUpdate();
        }
    }

    static Page write(Connection db, String id, Change change) throws SQLException {
        return write(db,id,change,0);
    }

    static Page write(Connection db,String id,Change change,long restore) throws SQLException {
        db.setAutoCommit(false);
        try {
            // 串行分配对局序号，锁定后重新比对编辑前的内容。
            if (db.getMetaData().getDatabaseProductName().equals("MySQL")) {
                try (var s=db.createStatement(); var r=s.executeQuery("SELECT id FROM rm_hero ORDER BY seq_no LIMIT 1 FOR UPDATE")) {
                    check(r.next());
                }
            }
            Snapshot data=SqlCatalog.read(db);
            Page old=page(data,id), p=change.draft();
            if (!old.equals(change.original())) throw new ResponseStatusException(CONFLICT);
            if (restore==0) validate(data,id,old,p);
            else {
                // 恢复只接受数据库中同一英雄的历史快照，忽略客户端草稿。
                p=History.lookup(db,id,restore);
                for (Match m:old.matches()) {
                    if (p.matches().stream().noneMatch(x->x.enemy().equals(m.enemy())))
                        execute(db,"DELETE FROM rm_matchup WHERE ally=? AND enemy=?",id,m.enemy());
                }
            }
            if (!p.guide().equals(old.guide())) {
                execute(db,"DELETE FROM rm_guide WHERE hero_id=?",id);
                if (!p.guide().isEmpty()) execute(db,"INSERT INTO rm_guide VALUES (?,?)",id,json.writeValueAsString(p.guide()));
            }
            if (!Objects.equals(p.build(),old.build())) {
                Build b=p.build();
                execute(db,"DELETE FROM rm_build WHERE hero_id=?",id);
                if (b!=null) execute(db,"INSERT INTO rm_build VALUES (?,?,?,?,?,?,?)",id,json.writeValueAsString(b.levels()),
                    json.writeValueAsString(b.items()),b.rune(),b.secondary(),b.gearNote(),b.runeNote());
            }
            if (!old.bans().equals(p.bans()) || !old.picks().equals(p.picks())) {
                execute(db,"DELETE FROM rm_advice WHERE hero_id=?",id);
                int i=0;
                String sql="INSERT INTO rm_advice VALUES (?,?,?,?,?,?)";
                for (Ban b:p.bans()) execute(db,sql,id,"ban",i++,b.target(),b.why(),b.reply());
                i=0;
                for (Pick b:p.picks()) execute(db,sql,id,"pick",i++,b.ours(),b.plan(),b.risk());
            }
            int seq;
            try (var s=db.createStatement();var r=s.executeQuery("SELECT COALESCE(MAX(seq_no),-1) FROM rm_matchup")) {
                r.next(); seq=r.getInt(1);
            }
            for (Match m:p.matches()) {
                if (old.matches().contains(m)) continue;
                String steps=json.writeValueAsString(m.steps());
                if (old.matches().stream().anyMatch(x->x.enemy().equals(m.enemy())))
                    execute(db,"UPDATE rm_matchup SET title=?,steps_json=? WHERE ally=? AND enemy=?",m.title(),steps,id,m.enemy());
                else execute(db,"INSERT INTO rm_matchup VALUES (?,?,?,?,?)",id,m.enemy(),++seq,m.title(),steps);
            }
            Page result=page(SqlCatalog.read(db),id);
            if (!result.equals(p)) throw new ResponseStatusException(CONFLICT);
            History.append(db,id,old,result,restore);
            db.commit();
            return result;
        } catch (SQLException | RuntimeException ex) {
            db.rollback();
            throw ex;
        }
    }
}

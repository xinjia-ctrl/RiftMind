package riftmind;

import java.sql.*;
import java.util.*;
import tools.jackson.databind.json.JsonMapper;

/** Local to one RiftMind process. No match identifiers, prompts, or generated text. */
final class ReviewArchive {
    private static final JsonMapper JSON=JsonMapper.builder().build();
    private final String url;
    ReviewArchive(String path) { url="jdbc:sqlite:"+path; }

    void load(Deque<ReviewMetrics.Trace> traces,Deque<ReviewMetrics.Evaluation> evaluations) throws SQLException {
        try (var db=DriverManager.getConnection(url); var s=db.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS review_log(seq INTEGER PRIMARY KEY, kind TEXT NOT NULL, payload TEXT NOT NULL)");
            s.execute("CREATE INDEX IF NOT EXISTS review_kind ON review_log(kind,seq)");
            read(db,"trace",100,ReviewMetrics.Trace.class,traces);
            read(db,"evaluation",20,ReviewMetrics.Evaluation.class,evaluations);
        }
    }

    private static <T> void read(Connection db,String kind,int limit,Class<T> type,Deque<T> target) throws SQLException {
        try (var q=db.prepareStatement("SELECT payload FROM review_log WHERE kind=? ORDER BY seq DESC LIMIT ?")) {
            q.setString(1,kind);
            q.setInt(2,limit);
            try (var rows=q.executeQuery()) {
                while (rows.next()) target.addLast(JSON.readValue(rows.getString(1),type));
            }
        }
    }

    void append(String kind,int limit,Object row) throws SQLException {
        try (var db=DriverManager.getConnection(url)) {
            db.setAutoCommit(false);
            try (var insert=db.prepareStatement("INSERT INTO review_log(kind,payload) VALUES (?,?)");
                 var prune=db.prepareStatement("DELETE FROM review_log WHERE kind=? AND seq < "+
                     "(SELECT seq FROM review_log WHERE kind=? ORDER BY seq DESC LIMIT 1 OFFSET ?)")) {
                insert.setString(1,kind);
                insert.setString(2,JSON.writeValueAsString(row));
                insert.executeUpdate();
                prune.setString(1,kind);
                prune.setString(2,kind);
                prune.setInt(3,limit-1);
                prune.executeUpdate();
                db.commit();
            } catch (SQLException | RuntimeException ex) {
                db.rollback();
                throw ex;
            }
        }
    }
}

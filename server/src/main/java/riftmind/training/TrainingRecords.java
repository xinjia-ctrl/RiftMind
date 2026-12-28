package riftmind.training;

import java.sql.*;
import java.util.HashSet;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The header retains the active plan. Old headers may still contain the two arrays. */
final class TrainingRecords {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private TrainingRecords() {}

    static void schema(Statement s) throws SQLException {
        s.execute("""
            CREATE TABLE IF NOT EXISTS training_sample(
                account TEXT NOT NULL REFERENCES training_backup(account) ON DELETE CASCADE,
                match_id TEXT NOT NULL, ordinal INTEGER NOT NULL, data TEXT NOT NULL,
                PRIMARY KEY(account,match_id), UNIQUE(account,ordinal))
            """);
        s.execute("""
            CREATE TABLE IF NOT EXISTS training_round(
                account TEXT NOT NULL REFERENCES training_backup(account) ON DELETE CASCADE,
                started INTEGER NOT NULL, ordinal INTEGER NOT NULL,
                champion TEXT NOT NULL, role TEXT NOT NULL, metric TEXT NOT NULL,
                queue INTEGER NOT NULL, data TEXT NOT NULL,
                PRIMARY KEY(account,started), UNIQUE(account,ordinal))
            """);
    }

    static boolean same(String left, String right) {
        if (java.util.Objects.equals(left, right)) return true;
        return left!=null && right!=null && JSON.readTree(left).equals(JSON.readTree(right));
    }

    static boolean valid(JsonNode state) {
        var ids = new HashSet<String>();
        var starts = new HashSet<Long>();
        for (var row : state.path("rows")) {
            if (!row.path("id").isString() || row.path("id").asString().isBlank()
                    || !ids.add(row.path("id").asString())) return false;
        }
        for (var round : state.path("history")) {
            if (round.has("queue") && (!round.path("queue").isIntegralNumber()
                    || !java.util.Set.of(0L,420L,440L).contains(round.path("queue").asLong()))) return false;
            if (!round.path("start").isIntegralNumber() || !starts.add(round.path("start").asLong())
                    || !round.path("champion").isString() || !round.path("role").isString()
                    || !round.path("metric").isString() || !round.path("results").isArray()
                    || round.path("results").size()!=3) return false;
        }
        return true;
    }

    static String replace(Connection db, String account, String payload) throws SQLException {
        for (String sql : new String[]{"DELETE FROM training_sample WHERE account=?",
                                      "DELETE FROM training_round WHERE account=?"}) {
            try (var clear=db.prepareStatement(sql)) {
                clear.setString(1,account);
                clear.executeUpdate();
            }
        }
        if (payload==null) return null;
        var header=(ObjectNode)JSON.readTree(payload);
        try (var sample=db.prepareStatement("INSERT INTO training_sample(account,match_id,ordinal,data) VALUES(?,?,?,?)");
             var round=db.prepareStatement("""
                 INSERT INTO training_round(account,started,ordinal,champion,role,metric,queue,data)
                 VALUES(?,?,?,?,?,?,?,?)
                 """)) {
            int i=0;
            for (var row : header.path("rows")) {
                sample.setString(1,account);
                sample.setString(2,row.path("id").asString());
                sample.setInt(3,i++);
                sample.setString(4,row.toString());
                sample.addBatch();
            }
            sample.executeBatch();
            i=0;
            for (var plan : header.path("history")) {
                round.setString(1,account);
                round.setLong(2,plan.path("start").asLong());
                round.setInt(3,i++);
                round.setString(4,plan.path("champion").asString());
                round.setString(5,plan.path("role").asString());
                round.setString(6,plan.path("metric").asString());
                round.setInt(7,plan.path("queue").asInt(0));
                round.setString(8,plan.toString());
                round.addBatch();
            }
            round.executeBatch();
        }
        header.putArray("rows");
        header.putArray("history");
        return header.toString();
    }

    static String assemble(Connection db, String account, String payload) throws SQLException {
        if (payload==null) return null;
        var header=(ObjectNode)JSON.readTree(payload);
        if (!header.path("rows").isEmpty() || !header.path("history").isEmpty()) return payload;
        fill(db,account,header,"rows","SELECT data FROM training_sample WHERE account=? ORDER BY ordinal");
        fill(db,account,header,"history","SELECT data FROM training_round WHERE account=? ORDER BY ordinal");
        return header.toString();
    }

    private static void fill(Connection db,String account,ObjectNode header,String field,String sql) throws SQLException {
        var items=header.putArray(field);
        try (var query=db.prepareStatement(sql)) {
            query.setString(1,account);
            try (var rows=query.executeQuery()) {
                while (rows.next()) items.add(JSON.readTree(rows.getString(1)));
            }
        }
    }
}

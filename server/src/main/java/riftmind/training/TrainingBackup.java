package riftmind.training;

import riftmind.Jdbc;

import java.sql.*;
import java.util.UUID;

/** One snapshot per local Riot ID. A deletion leaves a new revision to reject stale writes. */
final class TrainingBackup {
    record Snapshot(String version, String payload) {}
    private final String url;

    TrainingBackup(String path) {
        url = "jdbc:sqlite:" + path;
    }

    Snapshot access(String account, String expected, String payload) throws SQLException {
        try (var db = DriverManager.getConnection(url); var schema = db.createStatement()) {
            schema.execute("CREATE TABLE IF NOT EXISTS training_backup (" +
                "account TEXT PRIMARY KEY, version TEXT NOT NULL, payload TEXT)");
            schema.execute("PRAGMA foreign_keys=ON");
            TrainingRecords.schema(schema);
            if (expected == null) return Jdbc.transaction(db, () -> read(db, account));
            return Jdbc.transaction(db, () -> {
                // Write first so two concurrent clients cannot both pass a read/check/write.
                try (var seed = db.prepareStatement(
                        "INSERT OR IGNORE INTO training_backup(account,version) VALUES(?, '0')")) {
                    seed.setString(1, account);
                    seed.executeUpdate();
                }
                var current = read(db, account);
                if (TrainingRecords.same(payload, current.payload())) return current;
                if (!expected.equals(current.version())) return null;
                var next = new Snapshot(UUID.randomUUID().toString(), payload);
                try (var update = db.prepareStatement(
                        "UPDATE training_backup SET version=?,payload=? WHERE account=? AND version=?")) {
                    update.setString(1, next.version());
                    update.setString(2, TrainingRecords.replace(db, account, payload));
                    update.setString(3, account);
                    update.setString(4, expected);
                    if (update.executeUpdate() != 1) throw new SQLException("Stale training backup");
                }
                return next;
            });
        }
    }

    private Snapshot read(Connection db, String account) throws SQLException {
        try (var query = db.prepareStatement("SELECT version,payload FROM training_backup WHERE account=?")) {
            query.setString(1, account);
            try (var rows = query.executeQuery()) {
                return rows.next() ? new Snapshot(rows.getString(1), TrainingRecords.assemble(db,account,rows.getString(2))) : new Snapshot("0", null);
            }
        }
    }
}

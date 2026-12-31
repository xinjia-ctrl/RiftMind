package riftmind.training;

import riftmind.Jdbc;
import riftmind.training.BackupStore.Snapshot;
import riftmind.access.Vault;

import java.sql.*;
import java.util.UUID;

/** One snapshot per local Riot ID. A deletion leaves a new revision to reject stale writes. */
public final class TrainingBackup {
    private final String url;

    private final Vault vault;

    TrainingBackup(String path) { this(path,null); }

    TrainingBackup(String path, Vault vault) {
        this.vault = vault;
        url = "jdbc:sqlite:" + path;
    }

    public static void protect(String path,Vault vault) throws SQLException {
        new TrainingBackup(path,java.util.Objects.requireNonNull(vault)).initialize();
    }

    private static boolean protectedFormat(Statement schema) throws SQLException {
        try (var r = schema.executeQuery("PRAGMA user_version")) {
            if (!r.next() || r.getInt(1)>1) throw new SQLException("Unknown backup format");
            return r.getInt(1)==1;
        }
    }

    private void initialize() throws SQLException {
        try (var db = Jdbc.sqliteMigration(url); var schema = db.createStatement()) {
            schema.execute("CREATE TABLE IF NOT EXISTS training_backup (" +
                "account TEXT PRIMARY KEY, version TEXT NOT NULL, payload TEXT)");
            schema.execute("PRAGMA foreign_keys=ON");
            TrainingRecords.schema(schema);
            if (vault==null || protectedFormat(schema)) return;
            schema.execute("PRAGMA secure_delete=ON");
            Jdbc.transaction(db,()->{
                // Another connection may have migrated while this one waited for the lock.
                if (protectedFormat(schema)) return null;
                var accounts = new java.util.ArrayList<String>();
                try (var rows = schema.executeQuery("SELECT account FROM training_backup")) {
                    while (rows.next()) accounts.add(rows.getString(1));
                }
                // Assemble the old normalized rows before cascading their deletion.
                try (var insert = db.prepareStatement("INSERT INTO training_backup VALUES(?,?,?)");
                     var delete = db.prepareStatement("DELETE FROM training_backup WHERE account=?")) {
                    for (String old : accounts) {
                        var state = read(db,old,null);
                        String key = vault.index(old);
                        insert.setString(1,key);
                        insert.setString(2,state.version());
                        insert.setString(3,encode(key,state));
                        insert.executeUpdate();
                        delete.setString(1,old);
                        if (delete.executeUpdate()!=1) throw new SQLException("Snapshot changed");
                    }
                }
                schema.execute("PRAGMA user_version=1");
                return null;
            });
        }
    }

    private String encode(String key,Snapshot state) {
        return state.payload()==null ? null : vault.seal("backup/"+key+"/"+state.version(),state.payload());
    }

    Snapshot access(String name, String expected, String payload) throws SQLException {
        initialize();
        String account = vault==null ? name : vault.index(name);
        try (var db = DriverManager.getConnection(url); var schema = db.createStatement()) {
            schema.execute("PRAGMA foreign_keys=ON");
            if (expected == null) return Jdbc.transaction(db, () -> read(db, account,vault));
            return Jdbc.transaction(db, () -> {
                // Write first so two concurrent clients cannot both pass a read/check/write.
                try (var seed = db.prepareStatement(
                        "INSERT OR IGNORE INTO training_backup(account,version) VALUES(?, '0')")) {
                    seed.setString(1, account);
                    seed.executeUpdate();
                }
                var current = read(db, account,vault);
                if (TrainingRecords.same(payload, current.payload())) return current;
                if (!expected.equals(current.version())) return null;
                var next = new Snapshot(UUID.randomUUID().toString(), payload);
                try (var update = db.prepareStatement(
                        "UPDATE training_backup SET version=?,payload=? WHERE account=? AND version=?")) {
                    update.setString(1, next.version());
                    update.setString(2, vault==null ? TrainingRecords.replace(db, account, payload) : encode(account,next));
                    update.setString(3, account);
                    update.setString(4, expected);
                    if (update.executeUpdate() != 1) throw new SQLException("Stale training backup");
                }
                return next;
            });
        }
    }

    private Snapshot read(Connection db, String account,Vault key) throws SQLException {
        try (var query = db.prepareStatement("SELECT version,payload FROM training_backup WHERE account=?")) {
            query.setString(1, account);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) return new Snapshot("0",null);
                String version = rows.getString(1), payload = rows.getString(2);
                if (key==null) return new Snapshot(version,TrainingRecords.assemble(db,account,payload));
                return new Snapshot(version,payload==null ? null : key.open("backup/"+account+"/"+version,payload));
            }
        }
    }
}

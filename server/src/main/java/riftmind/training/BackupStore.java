package riftmind.training;

import java.sql.SQLException;

/** A null result signals a revision conflict. A deleted payload still has a revision. */
@FunctionalInterface
interface BackupStore {
    record Snapshot(String version,String payload) {}
    Snapshot access(String key,String expected,String payload) throws SQLException;
}

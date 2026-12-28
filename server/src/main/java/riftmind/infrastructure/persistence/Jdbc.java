package riftmind.infrastructure.persistence;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;

/** JDBC infrastructure shared by persistence adapters. */
public final class Jdbc {
    private Jdbc() {}

    public static HikariDataSource pool(String name, String url, String user, String password, int max) {
        var pool = new HikariDataSource();
        pool.setPoolName(name);
        pool.setJdbcUrl(url);
        pool.setUsername(user);
        pool.setPassword(password);
        pool.setMinimumIdle(0);
        pool.setMaximumPoolSize(max);
        pool.setConnectionTimeout(3000);
        pool.setValidationTimeout(1000);
        pool.setInitializationFailTimeout(-1);
        return pool;
    }

    @FunctionalInterface
    public interface Work<T> {
        T run() throws SQLException;
    }

    /**
     * The outer operation owns commit. Nested operations must reuse the caller's connection.
     * A failed rollback deliberately leaves auto-commit disabled so closing the connection
     * cannot accidentally commit a partially completed operation.
     */
    public static <T> T transaction(Connection db, Work<T> work) throws SQLException {
        if (!db.getAutoCommit()) {
            throw new SQLException("不能在已有事务中开启独立事务");
        }
        db.setAutoCommit(false);
        T result;
        try {
            result = work.run();
            db.commit();
        } catch (SQLException | RuntimeException | Error failure) {
            try {
                db.rollback();
                db.setAutoCommit(true);
            } catch (SQLException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        db.setAutoCommit(true);
        return result;
    }
}

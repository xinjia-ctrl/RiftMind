package riftmind;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.*;

public final class Jdbc {
    private Jdbc() {}

    static HikariDataSource pool(String name,String url,String user,String password,int max) {
        var pool=new HikariDataSource();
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

    // Reserve the writer before inspecting legacy rows. A deferred read-to-write
    // upgrade can fail immediately when a second connection is also migrating.
    public static Connection sqliteMigration(String url) throws SQLException {
        var options = new java.util.Properties();
        options.setProperty("transaction_mode","IMMEDIATE");
        return DriverManager.getConnection(url,options);
    }

    @FunctionalInterface
    public interface Work<T> { T run() throws SQLException; }

    // Only the outer operation owns commit. Nested writes use the caller's connection directly.
    public static <T> T transaction(Connection db,Work<T> work) throws SQLException {
        if (!db.getAutoCommit()) throw new SQLException("不能在已有事务中开启独立事务");
        db.setAutoCommit(false);
        T result;
        try {
            result=work.run();
            db.commit();
        } catch (SQLException | RuntimeException | Error failure) {
            try {
                db.rollback();
                // Changing auto-commit after a failed rollback could commit partial writes.
                db.setAutoCommit(true);
            } catch (SQLException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
        db.setAutoCommit(true);
        return result;
    }
}

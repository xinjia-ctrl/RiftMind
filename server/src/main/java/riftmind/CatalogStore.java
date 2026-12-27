package riftmind;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class CatalogStore implements AutoCloseable {
    private final Catalog local;
    private final HikariDataSource pool;

    public CatalogStore(Environment env) throws Exception {
        String url=env.getProperty("RIFTMIND_DB_URL","");
        local=new Catalog(Catalog.bundled());
        if (url.isBlank()) { pool=null; return; }
        String password=env.getProperty("RIFTMIND_DB_PASSWORD");
        if (!url.startsWith("jdbc:mysql://") || password==null || password.isBlank())
            throw new IllegalArgumentException("请检查 MySQL 地址和 RIFTMIND_DB_PASSWORD");
        pool=Jdbc.pool("riftmind-catalog",url,env.getProperty("RIFTMIND_DB_USER","riftmind"),password,4);
        try (var db=open()) {
            SqlCatalog.initialize(db,local.snapshot());
        } catch (Exception | Error failure) {
            close();
            throw failure;
        }
    }

    @Override @jakarta.annotation.PreDestroy
    public void close() { if (pool!=null) pool.close(); }

    Connection open() throws SQLException {
        if (pool==null) throw new SQLException("未配置 MySQL");
        return pool.getConnection();
    }

    String source() { return pool==null ? "snapshot" : "mysql"; }

    @FunctionalInterface
    interface Read<T> { T read(Connection db) throws SQLException; }

    <T> T snapshot(Read<T> read) throws SQLException {
        try (var db=open()) {
            db.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            return Jdbc.transaction(db,()->read.read(db));
        }
    }

    Catalog current() {
        if (pool==null) return local;
        try {
            return snapshot(db->new Catalog(SqlCatalog.read(db)));
        } catch (SQLException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"数据库暂不可用",error);
        }
    }
}

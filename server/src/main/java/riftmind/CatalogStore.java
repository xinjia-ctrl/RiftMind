package riftmind;

import java.sql.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class CatalogStore {
    private final Catalog local;
    private final String url, user, password;

    public CatalogStore(Environment env) throws Exception {
        url = env.getProperty("RIFTMIND_DB_URL", "");
        user = env.getProperty("RIFTMIND_DB_USER", "riftmind");
        password = env.getProperty("RIFTMIND_DB_PASSWORD");
        local = new Catalog(Catalog.bundled());
        if (!url.isBlank()) {
            if (!url.startsWith("jdbc:mysql://") || password == null || password.isBlank())
                throw new IllegalArgumentException("请检查 MySQL 地址和 RIFTMIND_DB_PASSWORD");
            try (var db = connect()) {
                SqlCatalog.initialize(db, local.snapshot());
            }
        }
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url,user,password);
    }

    String source() { return url.isBlank() ? "snapshot" : "mysql"; }

    Catalog current() {
        if (url.isBlank()) return local;
        try (var db = connect()) {
            db.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            db.setAutoCommit(false);
            var result = new Catalog(SqlCatalog.read(db));
            db.commit();
            return result;
        } catch (SQLException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "数据库暂不可用", error);
        }
    }
}

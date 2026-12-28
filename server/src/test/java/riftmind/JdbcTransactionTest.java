package riftmind;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

final class JdbcTransactionTest {
    private record Fixture(Connection connection, List<String> calls, boolean[] autoCommit, boolean failRollback) {}

    private static Fixture fixture(boolean failRollback) {
        var calls = new ArrayList<String>();
        var autoCommit = new boolean[]{true};
        Connection connection = (Connection) Proxy.newProxyInstance(
            Connection.class.getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                return switch (method.getName()) {
                    case "getAutoCommit" -> autoCommit[0];
                    case "setAutoCommit" -> {
                        autoCommit[0] = (boolean) args[0];
                        calls.add("autoCommit:" + autoCommit[0]);
                        yield null;
                    }
                    case "commit" -> { calls.add("commit"); yield null; }
                    case "rollback" -> {
                        calls.add("rollback");
                        if (failRollback) throw new SQLException("rollback failed");
                        yield null;
                    }
                    case "toString" -> "JdbcTransactionTestConnection";
                    default -> throw new UnsupportedOperationException(method.getName());
                };
            });
        return new Fixture(connection, calls, autoCommit, failRollback);
    }

    @Test
    void transactionContract() throws Exception { run(); }

    static void run() throws Exception {
        var success = fixture(false);
        assertEquals("ok", Jdbc.transaction(success.connection(), () -> {
            success.calls().add("work");
            return "ok";
        }));
        assertEquals(List.of("autoCommit:false", "work", "commit", "autoCommit:true"), success.calls());
        assertTrue(success.autoCommit()[0]);

        var failure = fixture(false);
        var original = new SQLException("write failed");
        assertSame(original, assertThrows(SQLException.class,
            () -> Jdbc.transaction(failure.connection(), () -> { throw original; })));
        assertEquals(List.of("autoCommit:false", "rollback", "autoCommit:true"), failure.calls());
        assertTrue(failure.autoCommit()[0]);

        var nested = fixture(false);
        nested.autoCommit()[0] = false;
        assertThrows(SQLException.class, () -> Jdbc.transaction(nested.connection(), () -> null));
        assertTrue(nested.calls().isEmpty());

        var rollbackFailure = fixture(true);
        var writeError = new SQLException("write failed");
        var thrown = assertThrows(SQLException.class,
            () -> Jdbc.transaction(rollbackFailure.connection(), () -> { throw writeError; }));
        assertSame(writeError, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertEquals("rollback failed", thrown.getSuppressed()[0].getMessage());
        assertFalse(rollbackFailure.autoCommit()[0],
            "回滚失败时不能恢复 auto-commit，避免归还连接时意外提交");
    }
    public static void main(String[] args) throws Exception { run(); }
}

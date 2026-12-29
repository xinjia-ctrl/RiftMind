package riftmind.access;

import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.sql.*;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import static java.nio.charset.StandardCharsets.UTF_8;

@Component
@Profile("accounts")
final class AccountStore {
    record User(UUID id, String name) {}
    record State(long version, String data) {}
    private final SecureRandom random = new SecureRandom();
    private final Path root;
    private final String url;
    private final byte[] invite;
    private static final int ITERATIONS = 600_000;

    AccountStore(Environment env) throws IOException, SQLException {
        var path = env.getRequiredProperty("RIFTMIND_ACCOUNTS_DIR");
        if (path.isBlank()) throw new IllegalArgumentException("需要独立的账号目录");
        root = Files.createDirectories(Path.of(path).toAbsolutePath());
        url = "jdbc:sqlite:" + root.resolve("accounts.sqlite");
        invite = env.getProperty("RIFTMIND_SIGNUP_CODE", "").getBytes(UTF_8);
        if (invite.length > 0 && invite.length < 16) throw new IllegalArgumentException("邀请码至少 16 字节");
        try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
            sql.execute("""
                CREATE TABLE IF NOT EXISTS users (
                  id TEXT PRIMARY KEY, name TEXT UNIQUE NOT NULL,
                  salt BLOB NOT NULL, rounds INTEGER NOT NULL, verifier BLOB NOT NULL,
                  revision INTEGER NOT NULL DEFAULT 0, workspace TEXT NOT NULL DEFAULT '{}')
                """);
        }
    }

    String backup(User user) { return root.resolve(user.id() + ".sqlite").toString(); }

    private static byte[] derive(String password, byte[] salt, int rounds) throws GeneralSecurityException {
        var key = new PBEKeySpec(password.toCharArray(), salt, rounds, 256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(key).getEncoded(); }
        finally { key.clearPassword(); }
    }

    User register(String name, String password, String code) throws SQLException, GeneralSecurityException {
        if (invite.length == 0 || !MessageDigest.isEqual(invite, code.getBytes(UTF_8))) return null;
        var user = new User(UUID.randomUUID(), name);
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        var verifier = derive(password, salt, ITERATIONS);
        try (var db = DriverManager.getConnection(url); var q = db.prepareStatement(
                "INSERT INTO users(id,name,salt,rounds,verifier) VALUES(?,?,?,?,?) ON CONFLICT(name) DO NOTHING")) {
            q.setString(1,user.id().toString());
            q.setString(2,name);
            q.setBytes(3,salt);
            q.setInt(4,ITERATIONS);
            q.setBytes(5,verifier);
            return q.executeUpdate()==1 ? user : null;
        }
    }

    User login(String name, String password) throws SQLException, GeneralSecurityException {
        User user = null;
        byte[] salt = new byte[16], verifier = new byte[32];
        int rounds = ITERATIONS;
        try (var db = DriverManager.getConnection(url); var q = db.prepareStatement(
                "SELECT id,salt,rounds,verifier FROM users WHERE name=?")) {
            q.setString(1,name);
            try (var row = q.executeQuery()) {
                if (row.next()) {
                    user = new User(UUID.fromString(row.getString(1)),name);
                    salt = row.getBytes(2);
                    rounds = row.getInt(3);
                    verifier = row.getBytes(4);
                }
            }
        }
        return MessageDigest.isEqual(verifier,derive(password,salt,rounds)) ? user : null;
    }

    State read(User user) throws SQLException {
        try (var db = DriverManager.getConnection(url); var q = db.prepareStatement(
                "SELECT revision,workspace FROM users WHERE id=?")) {
            q.setString(1,user.id().toString());
            try (var row = q.executeQuery()) {
                if (!row.next()) throw new SQLException("Unknown account");
                return new State(row.getLong(1),row.getString(2));
            }
        }
    }

    boolean save(User user, State state) throws SQLException {
        try (var db = DriverManager.getConnection(url); var q = db.prepareStatement(
                "UPDATE users SET workspace=?,revision=revision+1 WHERE id=? AND revision=?")) {
            q.setString(1,state.data());
            q.setString(2,user.id().toString());
            q.setLong(3,state.version());
            return q.executeUpdate()==1;
        }
    }
}

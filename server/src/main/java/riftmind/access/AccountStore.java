package riftmind.access;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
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
    record User(UUID id, String name, Vault vault) {}
    record State(long version, String data) {}
    private final SecureRandom random = new SecureRandom();
    private final Path root;
    private final String url;
    private final byte[] invite;
    private static final int ITERATIONS = 600_000;

    AccountStore(Environment env) throws IOException, SQLException {
        var path = env.getRequiredProperty("RIFTMIND_ACCOUNTS_DIR");
        if (path.isBlank()) throw new IllegalArgumentException("需要独立的账号目录");
        root = accountDirectory(Path.of(path).toAbsolutePath());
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

    private static Path accountDirectory(Path path) throws IOException {
        if (!path.getFileSystem().supportedFileAttributeViews().contains("posix"))
            return Files.createDirectories(path);
        var ownerOnly = PosixFilePermissions.fromString("rwx------");
        // Apply at creation, including for direct JAR startup. Never chmod a user-supplied directory.
        Files.createDirectories(path, PosixFilePermissions.asFileAttribute(ownerOnly));
        if (!ownerOnly.containsAll(Files.getPosixFilePermissions(path)))
            System.err.println("警告：账号目录允许其他用户或组访问，请检查 RIFTMIND_ACCOUNTS_DIR 的权限。");
        return path;
    }

    String url() { return url; }

    String backup(User user) { return root.resolve(user.id() + ".sqlite").toString(); }

    private static byte[] derive(String password, byte[] salt, int rounds) throws GeneralSecurityException {
        var key = new PBEKeySpec(password.toCharArray(), salt, rounds, 256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(key).getEncoded(); }
        finally { key.clearPassword(); }
    }

    User register(String name, String password, String code) throws SQLException, GeneralSecurityException {
        if (invite.length == 0 || !MessageDigest.isEqual(invite, code.getBytes(UTF_8))) return null;
        var id = UUID.randomUUID();
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        var verifier = derive(password, salt, ITERATIONS);
        var user = new User(id,name,new Vault(id,password,salt,ITERATIONS));
        try (var db = DriverManager.getConnection(url); var q = db.prepareStatement(
                "INSERT INTO users(id,name,salt,rounds,verifier,workspace) VALUES(?,?,?,?,?,?) ON CONFLICT(name) DO NOTHING")) {
            q.setString(1,user.id().toString());
            q.setString(2,name);
            q.setBytes(3,salt);
            q.setInt(4,ITERATIONS);
            q.setBytes(5,verifier);
            q.setString(6,user.vault().seal("workspace/0","{}"));
            return q.executeUpdate()==1 ? user : null;
        }
    }

    User login(String name, String password) throws SQLException, GeneralSecurityException {
        UUID id = null;
        byte[] salt = new byte[16], verifier = new byte[32];
        int rounds = ITERATIONS;
        try (var db = DriverManager.getConnection(url); var q = db.prepareStatement(
                "SELECT id,salt,rounds,verifier FROM users WHERE name=?")) {
            q.setString(1,name);
            try (var row = q.executeQuery()) {
                if (row.next()) {
                    id = UUID.fromString(row.getString(1));
                    salt = row.getBytes(2);
                    rounds = row.getInt(3);
                    verifier = row.getBytes(4);
                }
            }
        }
        if (!MessageDigest.isEqual(verifier,derive(password,salt,rounds)) || id==null) return null;
        var user = new User(id,name,new Vault(id,password,salt,rounds));
        migrate(user);
        return user;
    }

    private void migrate(User user) throws SQLException {
        try (var db = riftmind.Jdbc.sqliteMigration(url); var sql = db.createStatement()) {
            sql.execute("PRAGMA secure_delete=ON");
            riftmind.Jdbc.transaction(db,()->{
                try (var q = db.prepareStatement("SELECT revision,workspace FROM users WHERE id=?")) {
                    q.setString(1,user.id().toString());
                    try (var row = q.executeQuery()) {
                        if (!row.next()) throw new SQLException("Unknown account");
                        String old = row.getString(2);
                        if (old.startsWith("{")) {
                            if (!tools.jackson.databind.json.JsonMapper.builder().build().readTree(old).isObject())
                                throw new SQLException("Invalid workspace");
                            try (var update = db.prepareStatement("UPDATE users SET workspace=? WHERE id=? AND revision=?")) {
                                update.setString(1,user.vault().seal("workspace/"+row.getLong(1),old));
                                update.setString(2,user.id().toString());
                                update.setLong(3,row.getLong(1));
                                if (update.executeUpdate()!=1) throw new SQLException("Workspace changed");
                            }
                        } else user.vault().open("workspace/"+row.getLong(1),old);
                    }
                }
                return null;
            });
        }
        if (Files.isRegularFile(Path.of(backup(user))))
            riftmind.training.TrainingBackup.protect(backup(user),user.vault());
    }

    State read(User user) throws SQLException {
        try (var db = DriverManager.getConnection(url); var q = db.prepareStatement(
                "SELECT revision,workspace FROM users WHERE id=?")) {
            q.setString(1,user.id().toString());
            try (var row = q.executeQuery()) {
                if (!row.next()) throw new SQLException("Unknown account");
                return new State(row.getLong(1),user.vault().open("workspace/"+row.getLong(1),row.getString(2)));
            }
        }
    }

    boolean save(User user, State state) throws SQLException {
        try (var db = DriverManager.getConnection(url); var q = db.prepareStatement(
                "UPDATE users SET workspace=?,revision=revision+1 WHERE id=? AND revision=?")) {
            q.setString(1,user.vault().seal("workspace/"+(state.version()+1),state.data()));
            q.setString(2,user.id().toString());
            q.setLong(3,state.version());
            return q.executeUpdate()==1;
        }
    }
}

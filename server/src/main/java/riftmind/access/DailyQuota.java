package riftmind.access;

import java.sql.*;
import java.time.*;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/** Reserve immediately before an upstream attempt. A timeout can still incur a charge. */
@Service
@Profile("accounts")
public final class DailyQuota {
    public enum Provider { RIOT, DEEPSEEK }
    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();
    public static UUID owner() { return CURRENT.get(); }
    public interface Scope extends AutoCloseable { @Override void close(); }
    public static Scope bind(UUID id) {
        UUID prior = CURRENT.get();
        if (id==null) CURRENT.remove(); else CURRENT.set(id);
        return ()->{ if (prior==null) CURRENT.remove(); else CURRENT.set(prior); };
    }

    private final String url;
    private final int riot, deepseek;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired
    DailyQuota(AccountStore store, Environment env) throws SQLException {
        this(store.url(),env.getProperty("RIFTMIND_RIOT_DAILY",Integer.class,300),
            env.getProperty("RIFTMIND_DEEPSEEK_DAILY",Integer.class,30),Clock.systemUTC());
    }
    DailyQuota(String url,int riot,int deepseek,Clock clock) throws SQLException {
        if (riot<0 || deepseek<0) throw new IllegalArgumentException("每日额度不能为负数");
        this.url=url;
        this.riot=riot;
        this.deepseek=deepseek;
        this.clock=clock;
        try (var db=DriverManager.getConnection(url); var sql=db.createStatement()) {
            sql.execute("""
                CREATE TABLE IF NOT EXISTS daily_usage (
                  owner TEXT NOT NULL, provider TEXT NOT NULL, day TEXT NOT NULL, used INTEGER NOT NULL,
                  PRIMARY KEY(owner,provider))
                """);
        }
    }

    public boolean reserve(Provider provider) {
        UUID id=owner();
        int limit=provider==Provider.RIOT?riot:deepseek;
        if(id==null || limit==0) return false;
        try(var db=DriverManager.getConnection(url); var q=db.prepareStatement("""
            INSERT INTO daily_usage(owner,provider,day,used)
              SELECT id,?,?,1 FROM users WHERE id=?
            ON CONFLICT(owner,provider) DO UPDATE SET
              day=excluded.day, used=CASE WHEN day<excluded.day THEN 1 ELSE used+1 END
            WHERE day<excluded.day OR (day=excluded.day AND used<?)
            """)) {
            q.setString(1,provider.name());
            q.setString(2,LocalDate.now(clock).toString());
            q.setString(3,id.toString());
            q.setInt(4,limit);
            return q.executeUpdate()==1;
        } catch (SQLException ex) { throw new IllegalStateException("无法确认账号额度，已停止外部调用",ex); }
    }

    record Status(long version, int riotUsed, int riotLimit, int deepseekUsed, int deepseekLimit) {}
    Status status(UUID user) throws SQLException {
        try(var db=DriverManager.getConnection(url); var q=db.prepareStatement("""
            SELECT revision,
              COALESCE(MAX(CASE WHEN provider='RIOT' THEN used END),0),
              COALESCE(MAX(CASE WHEN provider='DEEPSEEK' THEN used END),0)
            FROM users LEFT JOIN daily_usage ON owner=id AND day=? WHERE id=? GROUP BY id
            """)) {
            q.setString(1,LocalDate.now(clock).toString());
            q.setString(2,user.toString());
            try(var r=q.executeQuery()){
                if (!r.next()) throw new SQLException("Unknown account");
                return new Status(r.getLong(1),r.getInt(2),riot,r.getInt(3),deepseek);
            }
        }
    }
}

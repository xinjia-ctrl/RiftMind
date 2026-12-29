package riftmind;

import riftmind.access.DailyQuota;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Shared upstream quota. Only the HTTP exchange and cooldown use this lock. */
@Component
final class RiotClient {
    record Reply(int status, String body, String retry) {}
    interface Transport { Reply get(String path) throws IOException, InterruptedException; }

    static final class Failure extends RuntimeException {
        final int status;
        final long retry;
        Failure(int status, String message) { this(status, message, 0); }
        Failure(int status, String message, long retry) {
            super(message);
            this.status=status;
            this.retry=retry;
        }
    }

    private static final JsonMapper JSON=JsonMapper.builder().build();
    private final Transport transport;
    @Autowired(required=false)
    private DailyQuota quota;
    private long retryAt;

    @Autowired
    RiotClient(Environment env) { this(client(env.getProperty("RIOT_API_KEY","").strip())); }
    RiotClient(Transport transport) { this.transport=transport; }

    private static Transport client(String key) {
        if (key.isEmpty()) return null;
        var http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
        return path -> {
            var req=HttpRequest.newBuilder(URI.create("https://asia.api.riotgames.com"+path))
                .timeout(Duration.ofSeconds(7)).header("X-Riot-Token",key).GET().build();
            var res=http.send(req,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new Reply(res.statusCode(),res.body(),res.headers().firstValue("Retry-After").orElse("60"));
        };
    }

    boolean configured() { return transport!=null; }
    void requireKey() {
        if (!configured()) throw new Failure(503,"未配置 Riot 密钥。请用 riot.command 启动，或先体验示例。");
    }

    JsonNode read(String path) {
        requireKey();
        try {
            var res=exchange(path);
            if (res.status()==401)
                throw new Failure(503,"Riot 401 未通过身份验证，请运行 ./riot.command --check-riot 检查密钥。");
            if (res.status()==403)
                throw new Failure(503,"Riot 403 拒绝访问，请检查密钥有效期和 API 权限。");
            if (res.status()==404) throw new Failure(404,path.endsWith("/timeline")
                ? "这场对局没有可用时间线，请换一场。":"未找到该账号，请核对游戏名和标签。");
            if (res.status()!=200) throw new Failure(502,"Riot 服务暂时不可用，请稍后重试。");
            return JSON.readTree(res.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new Failure(503,"查询已中断。");
        } catch (Failure ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw new Failure(502,"无法获取战绩，请检查网络或稍后重试。");
        }
    }

    private synchronized Reply exchange(String path) throws IOException, InterruptedException {
        if (retryAt>System.currentTimeMillis()) throw limited();
        if (quota!=null && !quota.reserve(DailyQuota.Provider.RIOT))
            throw new Failure(429,"今日 Riot 请求额度已用完。");
        var res=transport.get(path);
        if (res.status()==429) {
            int wait;
            try { wait=Integer.parseInt(res.retry()); } catch (NumberFormatException ex) { wait=60; }
            retryAt=System.currentTimeMillis()+1000L*Math.max(1,wait);
            throw limited();
        }
        return res;
    }

    private Failure limited() {
        long seconds=Math.max(1,(retryAt-System.currentTimeMillis()+999)/1000);
        return new Failure(429,"Riot 请求已限流，请在 "+seconds+" 秒后重试。",seconds);
    }
}

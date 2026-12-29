package riftmind;

import io.lettuce.core.*;
import io.lettuce.core.api.StatefulRedisConnection;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnProperty(name="RIFTMIND_REDIS_PORT")
final class ReviewRedis implements DisposableBean {
    static final JsonMapper JSON=JsonMapper.builder().build();
    private final String script=new ClassPathResource("review-jobs.lua").getContentAsString(StandardCharsets.UTF_8);
    private final String digest;
    private final RedisClient client;
    private final StatefulRedisConnection<String,String> connection;
    private final String prefix;
    private final int concurrency;
    ReviewRedis(Environment env) throws IOException {
        int port=env.getRequiredProperty("RIFTMIND_REDIS_PORT",Integer.class);
        String namespace=env.getProperty("RIFTMIND_REDIS_NAMESPACE","local");
        if (!namespace.matches("[a-zA-Z0-9_-]{1,48}")) throw new IllegalArgumentException("Redis 命名空间无效");
        concurrency=env.getProperty("RIFTMIND_REDIS_CONCURRENCY",Integer.class,1);
        if (concurrency<1 || concurrency>4) throw new IllegalArgumentException("RIFTMIND_REDIS_CONCURRENCY 必须为 1 至 4");
        prefix="riftmind:v59:"+namespace+":";
        var uri=RedisURI.Builder.redis("127.0.0.1",port).withTimeout(Duration.ofSeconds(2));
        String password=env.getProperty("RIFTMIND_REDIS_PASSWORD","");
        if (!password.isBlank()) uri.withPassword(password.toCharArray());
        client=RedisClient.create(uri.build());
        client.setOptions(ClientOptions.builder().disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS).build());
        try {
            connection=client.connect();
            digest=connection.sync().digest(script);
        }
        catch (RuntimeException e) { client.shutdown(); throw e; }
    }
    List<String> transition(String op,String id,String token,String input,String extra) {
        var commands=connection.sync();
        String[] keys={prefix}, args={op,id,token,input,extra,Integer.toString(concurrency)};
        try {
            return commands.evalsha(digest,ScriptOutputType.MULTI,keys,args);
        } catch (RedisNoScriptException missing) {
            // Only NOSCRIPT guarantees the transition has not run. Never replay a timeout.
            return commands.eval(script,ScriptOutputType.MULTI,keys,args);
        }
    }
    void cache(String id,List<RiotHistory.Game> games) {
        connection.sync().setex(prefix+"snapshot:"+id,600,JSON.writeValueAsString(games));
    }
    List<RiotHistory.Game> lookup(String id) {
        String raw=connection.sync().get(prefix+"snapshot:"+id);
        return raw==null?null:List.of(JSON.readValue(raw,RiotHistory.Game[].class));
    }
    public void destroy() { connection.close(); client.shutdown(); }
}

package riftmind;

import java.sql.*;
import java.util.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.concurrent.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;
import riftmind.Knowledge.Doc;

@Service
public class VectorIndex {
    private static final String SPACE = Knowledge.PATCH + "/bge-small-zh-v1.5";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final String url, user, password;
    private volatile List<Doc> ready = List.of();
    private volatile boolean building;
    private volatile long retryAfter;
    private final Map<String,String> cache=new LinkedHashMap<>(128,0.75f,true) {
        protected boolean removeEldestEntry(Map.Entry<String,String> eldest) { return size()>128; }
    };

    private String queryVector(String query) throws Exception {
        synchronized (cache) {
            var found=cache.get(query);
            if (found!=null) return found;
        }
        String vector=embed(List.of("为这个句子生成表示以用于检索相关文章："+query),4).get(0);
        synchronized (cache) { cache.put(query,vector); }
        return vector;
    }

    public VectorIndex(Environment env) {
        url = env.getProperty("RIFTMIND_PG_URL","");
        user = env.getProperty("RIFTMIND_PG_USER","riftmind");
        password = env.getProperty("RIFTMIND_PG_PASSWORD","");
    }
    boolean enabled() { return !url.isBlank(); }
    String mode() { return building ? "indexing" : "keyword"; }
    private Connection open() throws SQLException {
        return DriverManager.getConnection(url,user,password);
    }

    private List<String> embed(List<String> texts, int seconds) throws Exception {
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:18166/embed"))
            .timeout(Duration.ofSeconds(seconds)).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(texts))).build();
        var response = http.send(req,HttpResponse.BodyHandlers.ofString());
        if (response.statusCode()!=200) throw new IllegalStateException("编码服务无响应");
        var rows = JSON.readValue(response.body(),float[][].class);
        if (rows.length!=texts.size()) throw new IllegalArgumentException("向量数量不符");
        List<String> result = new ArrayList<>();
        for (float[] row : rows) {
            if (row.length!=512) throw new IllegalArgumentException("向量维度不符");
            double norm=0;
            for (float value:row) norm+=(double)value*value;
            if (!Double.isFinite(norm) || norm==0) throw new IllegalArgumentException("无效向量");
            result.add(Arrays.toString(row));
        }
        return result;
    }

    synchronized void prepare(List<Doc> docs) {
        if (!enabled() || building || ready.equals(docs) || System.currentTimeMillis()<retryAfter) return;
        building = true;
        ready = List.of();
        Thread worker = new Thread(() -> {
            try {
                sync(docs);
                ready = docs;
                System.out.println("知识库向量已就绪："+docs.size());
            } catch (Exception ex) {
                retryAfter = System.currentTimeMillis()+30000;
                System.err.println("向量索引暂不可用，保留关键词检索："+ex.getClass().getSimpleName());
            } finally {
                building = false;
            }
        },"riftmind-index");
        worker.setDaemon(true);
        worker.start();
    }

    private void sync(List<Doc> docs) throws Exception {
        try (var db = open(); var s = db.createStatement()) {
            s.execute("CREATE EXTENSION IF NOT EXISTS vector");
            s.execute("""
                CREATE TABLE IF NOT EXISTS rm_knowledge (
                    space text NOT NULL, id text NOT NULL, body text NOT NULL,
                    embedding vector(512) NOT NULL, PRIMARY KEY(space,id))
                """);
            Map<String,String> existing = new HashMap<>();
            try (var q = db.prepareStatement("SELECT id,body FROM rm_knowledge WHERE space=?")) {
                q.setString(1,SPACE);
                try (var r=q.executeQuery()) {
                    while (r.next()) existing.put(r.getString(1),r.getString(2));
                }
            }
            List<Doc> changes = new ArrayList<>();
            for (Doc d : docs) if (!d.content().equals(existing.remove(d.id()))) changes.add(d);
            db.setAutoCommit(false);
            try (var upsert = db.prepareStatement("""
                    INSERT INTO rm_knowledge VALUES (?,?,?,CAST(? AS vector))
                    ON CONFLICT(space,id) DO UPDATE SET body=excluded.body,embedding=excluded.embedding
                    """)) {
                for (int i=0;i<changes.size();i+=24) {
                    var batch=changes.subList(i,Math.min(i+24,changes.size()));
                    var encoded=embed(batch.stream().map(Doc::content).toList(),60);
                    for (int j=0;j<batch.size();j++) {
                        var d=batch.get(j);
                        upsert.setString(1,SPACE);
                        upsert.setString(2,d.id());
                        upsert.setString(3,d.content());
                        upsert.setString(4,encoded.get(j));
                        upsert.addBatch();
                    }
                    upsert.executeBatch();
                }
            }
            try (var delete=db.prepareStatement("DELETE FROM rm_knowledge WHERE space=? AND id=?")) {
                for (String id : existing.keySet()) {
                    delete.setString(1,SPACE);
                    delete.setString(2,id);
                    delete.addBatch();
                }
                delete.executeBatch();
            }
            db.commit();
        }
    }

    List<String> search(List<Doc> docs,List<Doc> allowed,String query) {
        if (!enabled() || allowed.isEmpty()) return List.of();
        if (!ready.equals(docs)) {
            prepare(docs);
            return List.of();
        }
        try {
            String vector = queryVector(query);
            // 先限定版本和候选英雄，避免全库 Top K 挤掉低频对局。
            boolean filtered = allowed.size()!=docs.size();
            String filter = filtered ? " AND id IN ("+String.join(",",Collections.nCopies(allowed.size(),"?"))+")" : "";
            try (var db=open(); var q=db.prepareStatement(
                    "SELECT id FROM rm_knowledge WHERE space=?"+filter+" ORDER BY embedding <=> CAST(? AS vector),id LIMIT 40")) {
                int n=1;
                q.setString(n++,SPACE);
                if (filtered) for (Doc d : allowed) q.setString(n++,d.id());
                q.setString(n,vector);
                var ids = new ArrayList<String>();
                try (var rows=q.executeQuery()) {
                    while (rows.next()) ids.add(rows.getString(1));
                }
                return ready.equals(docs)?ids:List.of();
            }
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            return List.of();
        }
    }
}

package riftmind;

import riftmind.knowledge.Doc;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class ExternalSmokeTest {
    private static String required(String name) {
        String value = System.getenv(name);
        assertTrue(value != null && !value.isBlank(), name + " is required");
        return value;
    }

    private static String port(String name) {
        return Integer.toString(Integer.parseInt(required(name)));
    }

    @Test
    @EnabledIfEnvironmentVariable(named="RIFTMIND_TEST_MYSQL_PORT", matches=".+")
    void mysqlCatalog() throws Exception {
        var env = new MockEnvironment()
            .withProperty("RIFTMIND_DB_URL", "jdbc:mysql://127.0.0.1:" + port("RIFTMIND_TEST_MYSQL_PORT")
                + "/riftmind_smoke?sslMode=REQUIRED&characterEncoding=UTF-8&connectTimeout=3000")
            .withProperty("RIFTMIND_DB_PASSWORD", required("RIFTMIND_TEST_DB_PASSWORD"));
        try (var store = new CatalogStore(env)) {
            assertEquals("mysql", store.source());
            assertEquals(Catalog.bundled(), store.current().snapshot());
            try (var db=store.open()) {
                History.initialize(db);
                var first=store.current().snapshot().matches().get(0);
                var m=new Catalog.Match(first.ally(),first.enemy(),"测试草稿",List.of("开局","三级","六级","撤退"));
                var preview=GuideReview.stage(db,new GuideReview.Batch(m.ally(),Knowledge.PATCH,"CI",List.of(m),false));
                assertNull(preview.ticket());
                assertTrue(preview.change().draft().matches().contains(m));
                assertEquals(preview.change().original().matches().size(),preview.change().draft().matches().size());
                var batch=new GuideReview.Batch(m.ally(),Knowledge.PATCH,"CI",List.of(m),true);
                var ticket=GuideReview.stage(db,batch).ticket();
                try {
                    assertEquals("PENDING",ticket.state());
                    assertEquals(409,assertThrows(org.springframework.web.server.ResponseStatusException.class,
                        ()->GuideReview.stage(db,batch)).getStatusCode().value());
                    assertEquals(Catalog.bundled(),store.current().snapshot());
                } finally {
                    GuideReview.decide(db,ticket.key(),new GuideReview.Decision(false,"测试结束"));
                }
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named="RIFTMIND_TEST_PG_PORT", matches=".+")
    void pgvectorIndex() throws Exception {
        var env = new MockEnvironment()
            .withProperty("RIFTMIND_PG_URL", "jdbc:postgresql://127.0.0.1:" + port("RIFTMIND_TEST_PG_PORT")
                + "/riftmind_smoke")
            .withProperty("RIFTMIND_PG_PASSWORD", required("RIFTMIND_TEST_DB_PASSWORD"));
        // Use a deterministic encoder so CI exercises the real index without model downloads.
        var http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var json = JsonMapper.builder().build();
        http.createContext("/embed", exchange -> {
            try (exchange) {
                var texts = json.readValue(exchange.getRequestBody(), String[].class);
                var vectors = new float[texts.length][512];
                for (int i=0; i<texts.length; i++) vectors[i][texts[i].contains("纳尔") ? 0 : 1] = 1;
                var bytes = json.writeValueAsBytes(vectors);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        http.start();
        var docs = List.of(new Doc("a","打法","Ahri","","阿狸","打法"),
                           new Doc("g","打法","Gnar","","纳尔","打法"));
        try (var index = new VectorIndex(env, URI.create("http://127.0.0.1:" + http.getAddress().getPort() + "/embed"))) {
            index.prepare(docs);
            for (int i=0; i<200 && index.mode().equals("indexing"); i++) Thread.sleep(50);
            assertEquals(List.of("g","a"), index.search(docs, docs, "纳尔"));
            assertEquals(List.of("a"), index.search(docs, docs.subList(0,1), "纳尔"));
        } finally {
            http.stop(0);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named="RIFTMIND_SMOKE_RIOT", matches="true")
    void riotAccount() {
        var env = new MockEnvironment().withProperty("RIOT_API_KEY", required("RIOT_API_KEY"));
        var id = required("RIFTMIND_TEST_RIOT_ID").split("#", -1);
        assertEquals(2, id.length);
        var path = new StringJoiner("/");
        for (var segment : id) {
            assertFalse(segment.isBlank() || segment.matches("\\.{1,2}"));
            path.add(URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+","%20"));
        }
        var account = new RiotClient(env).read("/riot/account/v1/accounts/by-riot-id/" + path);
        assertFalse(account.path("puuid").asString("").isBlank());
    }

    @Test
    @EnabledIfEnvironmentVariable(named="RIFTMIND_SMOKE_DEEPSEEK", matches="true")
    void deepSeekCompletion() {
        var env = new MockEnvironment().withProperty("DEEPSEEK_API_KEY", required("DEEPSEEK_API_KEY"));
        var reply = new DeepSeek(null, null, env).complete("Reply with OK.", "ping", 16);
        assertEquals("", reply.error());
        assertFalse(reply.text().isBlank());
    }
}

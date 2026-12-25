package riftmind;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import riftmind.RiotHistory.*;

public class RiotHistoryTest {
    @Test public void contract() throws Exception {
        var calls=new ArrayList<String>();
        var api=new RiotHistory(path -> {
            calls.add(path);
            return switch (calls.size()) {
                case 1 -> new Reply(200,"{\"puuid\":\"private-id\"}","");
                case 2 -> new Reply(200,"[\"KR_99\",\"JP1_41\",\"JP1_42\"]","");
                case 3 -> new Reply(404,"","");
                case 4 -> new Reply(200,"""
                    {"info":{"gameDuration":1500,"gameStartTimestamp":1700000000000,"queueId":420,"participants":[
                    {"puuid":"other","teamId":200,"championName":"Camille","teamPosition":"TOP"},
                    {"puuid":"private-id","teamId":100,"championName":"Gnar","teamPosition":"TOP","win":true,
                     "kills":4,"deaths":2,"assists":6,"totalMinionsKilled":180,"neutralMinionsKilled":5}]}}
                    ""","");
                default -> throw new AssertionError(path);
            };
        });
        var mvc=MockMvcBuilders.standaloneSetup(api).build();
        String body=mvc.perform(post("/api/v1/riot/history").contentType("application/json")
            .content("{\"riotId\":\"A B#JP1\",\"queue\":420}")).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.games.length()").value(1))
            .andExpect(jsonPath("$.games[0].opponent").value("Camille")).andExpect(jsonPath("$.games[0].cs").value(185))
            .andExpect(jsonPath("$.skipped").value(1)).andReturn().getResponse().getContentAsString();
        assertFalse(body.contains("private-id"));
        assertTrue(calls.get(0).endsWith("/A%20B/JP1"));
        assertTrue(calls.get(1).endsWith("/private-id/ids?start=0&count=5&queue=420"));
        assertTrue(calls.get(2).endsWith("/JP1_41"));
        assertEquals(400,api.history(new Query("bad",0)).getStatusCode().value());
        var query=new Query("abc#JP1",0);
        for(int code : List.of(401,403,404,500)) {
            var error=new RiotHistory(path -> new Reply(code,"",""));
            assertEquals(code==404 ? 404 : code==500 ? 502 : 503,error.history(query).getStatusCode().value());
        }
        var limited=new RiotHistory(path -> { calls.add(path); return new Reply(429,"","120"); });
        assertEquals(429,limited.history(query).getStatusCode().value());
        assertEquals(429,limited.history(query).getStatusCode().value());
        assertEquals(5,calls.size());
        assertEquals(503,new RiotHistory((Transport)null).history(query).getStatusCode().value());
    }
    public static void main(String[] args) throws Exception { new RiotHistoryTest().contract(); }
}

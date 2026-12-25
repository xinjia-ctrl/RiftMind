package riftmind;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
public class CoachModel {
    @FunctionalInterface
    interface Sink { void send(String text) throws IOException; }
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final boolean enabled;
    public CoachModel(Environment env) {
        enabled = env.getProperty("RIFTMIND_COACH",Boolean.class,false);
    }

    boolean enabled() { return enabled; }

    List<String> plan(String question,List<String> tools) throws IOException {
        return select("plan",question,tools,s -> {})
            .map(s -> List.of(s.split(",",-1))).orElse(List.of());
    }

    boolean answer(String question,List<String> choices,Sink sink) throws IOException {
        return select("answer",question,choices,sink).isPresent();
    }

    private Optional<String> select(String task,String question,List<String> choices,Sink sink) throws IOException {
        if (!enabled || choices.isEmpty() || choices.stream().anyMatch(s -> s.length()>500)) return Optional.empty();
        HttpURLConnection conn = (HttpURLConnection) URI.create("http://127.0.0.1:18167/choose")
            .toURL().openConnection(Proxy.NO_PROXY);
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(1000);
        boolean planning = task.equals("plan");
        conn.setReadTimeout(planning ? 5000 : 12000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type","application/json");
        try {
            try (var request = conn.getOutputStream()) {
                request.write(JSON.writeValueAsBytes(Map.of("task",task,"question",question,"choices",choices)));
            } catch (IOException offline) { return Optional.empty(); }
            StringBuilder result = new StringBuilder();
            Reader reader;
            try { reader = new InputStreamReader(conn.getInputStream(),StandardCharsets.UTF_8); }
            catch (IOException offline) { return Optional.empty(); }
            try (reader) {
                char[] chars = new char[128];
                for (;;) {
                    int n;
                    try { n = reader.read(chars); }
                    catch (IOException interrupted) { return Optional.empty(); }
                    if (n<0) break;
                    String part = new String(chars,0,n);
                    result.append(part);
                    if (planning) {
                        if (result.length()>32) return Optional.empty();
                        continue;
                    }
                    // Do not forward text outside the allowed evidence, even if the runner malfunctions.
                    String prefix = result.toString();
                    if (choices.stream().noneMatch(s -> s.startsWith(prefix))) return Optional.empty();
                    sink.send(part);
                }
            }
            return (planning || choices.contains(result.toString())) ? Optional.of(result.toString()) : Optional.empty();
        } finally {
            conn.disconnect();
        }
    }
}

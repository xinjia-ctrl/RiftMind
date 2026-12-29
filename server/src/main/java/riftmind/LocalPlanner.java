package riftmind;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;
import tools.jackson.databind.json.JsonMapper;

/** Loopback grammar-constrained planner. No credentials, account data or free-form replies. */
final class LocalPlanner {
    interface Transport { String choose(String question,List<String> choices) throws IOException,InterruptedException; }
    private final Transport transport;
    private final ModelCircuit circuit=new ModelCircuit();
    private final Semaphore slot=new Semaphore(1);
    LocalPlanner(Transport transport) { this.transport=transport; }

    static LocalPlanner loopback() {
        var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
        var json=JsonMapper.builder().build();
        return new LocalPlanner((question,choices)->{
            var body=json.writeValueAsString(Map.of("question",question,"choices",choices,"task","plan"));
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:18167/choose"))
                .timeout(Duration.ofSeconds(6)).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            if (response.statusCode()!=200) throw new IOException("Local planner unavailable");
            return response.body();
        });
    }

    List<String> plan(String question,List<String> options) {
        // Local planning cannot reassign champions, draft roles or comparison directions.
        var choices=options.stream().filter(x->!x.contains("·")).toList();
        if (choices.isEmpty() || Thread.currentThread().isInterrupted() || !slot.tryAcquire()) return List.of();
        try {
            if (!circuit.available()) return List.of();
            String reply=transport.choose(question,choices).strip();
            var labels=Arrays.stream(reply.split(",",-1)).map(String::strip).toList();
            if (labels.size()>CoachPlan.LIMIT || !choices.containsAll(labels)
                    || new HashSet<>(labels).size()!=labels.size()) {
                circuit.failed();
                return List.of();
            }
            circuit.success();
            return labels;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (IOException | RuntimeException ex) {
            circuit.failed();
            return List.of();
        } finally { slot.release(); }
    }
}

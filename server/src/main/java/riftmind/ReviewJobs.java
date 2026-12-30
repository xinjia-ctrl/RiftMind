package riftmind;

import riftmind.review.EventSink;

import java.io.*;
import java.util.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

/** Job receipts with an optional shared Redis queue. A lost HTTP connection never schedules another model call. */
public class ReviewJobs {
    public record Submit(UUID id,ReviewAgent.Query query) {}
    public record Cursor(UUID id,int after) {}
    public record Event(String type,Object data) {}
    public record Page(String state,int next,List<Event> events) {}
    interface Runner { void run(ReviewAgent.Query query,EventSink out) throws IOException; }

    private final ReviewQueue queue;
    private final long deadlineMs;

    ReviewJobs(ReviewQueue queue,long deadlineMs) {
        this.queue=queue;
        this.deadlineMs=deadlineMs;
    }

    String mode() { return queue.mode(); }

    Page enqueue(Submit request) {
        if (request.id()==null || request.query()==null) throw new ResponseStatusException(BAD_REQUEST);
        ReviewAgent.validate(request.query());
        return queue.submit(request,deadlineMs);
    }

    Page read(Cursor cursor,boolean cancel) { return queue.read(cursor,cancel); }
}

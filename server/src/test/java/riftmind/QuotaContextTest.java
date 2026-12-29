package riftmind;

import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import riftmind.access.DailyQuota;
import static org.junit.jupiter.api.Assertions.*;

class QuotaContextTest {
    @Test void streamingAndAgentWorkersKeepOwner() throws Exception {
        var owner=UUID.randomUUID();
        var seen=new AtomicReference<UUID>();
        var model=new DeepSeek(null,null,body->{
            seen.set(DailyQuota.owner());
            return new DeepSeek.Reply(429,"");
        });
        StreamingResponseBody response;
        try (var scope=DailyQuota.bind(owner)) {
            response=Sse.response(out->new ReviewTeam.Training(model).ask(new ReviewTeam.TrainingTask(
                "训练",List.of(),new ReviewAgent.Report("",List.of(),"","",List.of()),List.of(),null,""))).getBody();
        }
        var worker=Executors.newSingleThreadExecutor();
        try {
            assertNull(worker.submit(()->{
                response.writeTo(new ByteArrayOutputStream());
                return DailyQuota.owner();
            }).get(10,TimeUnit.SECONDS));
            assertEquals(owner,seen.get());
        } finally {worker.shutdownNow();}
    }
}

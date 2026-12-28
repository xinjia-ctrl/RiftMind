package riftmind;

import java.nio.file.Files;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

final class TrainingBackupTest {
    @Test void roundTrip() throws Exception {
        var path = Files.createTempFile("training-", ".sqlite");
        var pool = Executors.newFixedThreadPool(2);
        try {
            var store = new TrainingBackup(path.toString());
            var first = store.access("a", "0", "first");
            assertEquals(first, store.access("a", "0", "first"));
            assertNull(store.access("b", null, null).payload());
            var a = pool.submit(() -> store.access("a", first.version(), "second"));
            var b = pool.submit(() -> store.access("a", first.version(), "third"));
            var left = a.get();
            var right = b.get();
            assertTrue((left == null) != (right == null));
            var latest = new TrainingBackup(path.toString()).access("a", null, null);
            assertEquals(left == null ? right : left, latest);
            assertNull(store.access("a", first.version(), null));
            assertNull(store.access("a", latest.version(), null).payload());
            assertNull(store.access("a", "0", "first"));
        } finally {
            pool.shutdownNow();
            Files.deleteIfExists(path);
        }
    }

    @Test void localOnly() throws Exception {
        var path = Files.createTempFile("training-api-", ".sqlite");
        try {
            var api = new TrainingBackupController(path.toString());
            var request = new MockHttpServletRequest();
            request.setLocalPort(8098);
            request.setRemoteAddr("127.0.0.1");
            request.addHeader("Host","127.0.0.1:8098");
            request.addHeader("Origin","http://127.0.0.1:8098");
            var read = new TrainingBackupController.Request("player#jp1",null,null,"read");
            assertEquals(403,assertThrows(ResponseStatusException.class,
                () -> api.backup(request,read)).getStatusCode().value());
            request.addHeader("X-RiftMind-Training","1");
            var invalid = new TrainingBackupController.Request("player#jp1","0","{}","save");
            assertEquals(400,assertThrows(ResponseStatusException.class,
                () -> api.backup(request,invalid)).getStatusCode().value());
            var save = new TrainingBackupController.Request(" Player#JP1 ","0",
                "{\"rows\":[],\"history\":[]}","save");
            var result = api.backup(request,save).getBody();
            assertNotNull(result);
            assertEquals(result,api.backup(request,read).getBody());
            var stale = new TrainingBackupController.Request("player#jp1","0",null,"delete");
            assertEquals(409,assertThrows(ResponseStatusException.class,
                () -> api.backup(request,stale)).getStatusCode().value());
            request.setRemoteAddr("192.0.2.10");
            assertEquals(403,assertThrows(ResponseStatusException.class,
                () -> api.backup(request,read)).getStatusCode().value());
        } finally {
            Files.deleteIfExists(path);
        }
    }

    public static void main(String[] args) throws Exception {
        new TrainingBackupTest().roundTrip();
        new TrainingBackupTest().localOnly();
    }
}

package riftmind.access;

import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class AccountsTest {
    @TempDir Path dir;
    private final String invite = UUID.randomUUID().toString();
    private final String password = UUID.randomUUID().toString();

    @Test void privateDirectoryOnDirectStartup() throws Exception {
        Assumptions.assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"));
        var path = dir.resolve("private").resolve("accounts");
        var env = new MockEnvironment().withProperty("RIFTMIND_ACCOUNTS_DIR",path.toString());
        new AccountStore(env);
        assertEquals(PosixFilePermissions.fromString("rwx------"),Files.getPosixFilePermissions(path));
        var existing = PosixFilePermissions.fromString("rwxr-x---");
        Files.setPosixFilePermissions(path,existing);
        new AccountStore(env);
        assertEquals(existing,Files.getPosixFilePermissions(path));
    }

    @Test void registrationAndRestart() throws Exception {
        var env = new MockEnvironment().withProperty("RIFTMIND_ACCOUNTS_DIR",dir.toString());
        var closed = new AccountStore(env);
        assertNull(closed.register("alice", password, ""));
        var store = new AccountStore(env.withProperty("RIFTMIND_SIGNUP_CODE",invite));
        assertNull(store.register("alice",password,"wrong"));
        var a = store.register("alice",password,invite);
        var b = store.register("bob",password,invite);
        assertNotEquals(store.backup(a),store.backup(b));
        assertNull(store.register("alice",password,invite));
        assertNull(store.login("alice","incorrect"));
        assertNull(store.login("unknown",password));
        var update = new AccountStore.State(0,"{\"rm.saved\":\"[]\"}");
        assertTrue(store.save(a,update));
        assertFalse(store.save(a,update));
        var reopened = new AccountStore(env.withProperty("RIFTMIND_SIGNUP_CODE",""));
        a = reopened.login("alice",password);
        assertNotNull(a);
        assertEquals(new AccountStore.State(1,update.data()),reopened.read(a));
        assertEquals(new AccountStore.State(0,"{}"),reopened.read(b));
    }

    private MockHttpServletRequest session(String name) {
        var request = new MockHttpServletRequest("POST","/api/v1/training/backup");
        var user = new AccountStore.User(UUID.randomUUID(),name,null);
        var login = new AccountGate.Login(user, UUID.randomUUID().toString());
        request.getSession().setAttribute(AccountGate.LOGIN,login);
        request.setLocalPort(8099);
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("Host","127.0.0.1:8099");
        request.addHeader("Origin","http://127.0.0.1:8099");
        request.addHeader("X-RiftMind-Session",login.nonce());
        return request;
    }

    @Test void sessionRoutesRequireTheDeclaredVerbAndPath() throws Exception {
        var filter = new AccountGate(new AccountStore(new MockEnvironment()
            .withProperty("RIFTMIND_ACCOUNTS_DIR",dir.toString())));
        for (var route : java.util.List.of("GET /api/v1/catalog","GET /api/v1/heroes/Gnar",
                "POST /api/v1/catalog","POST /api/v1/heroes/Gnar","GET /api/v1/heroes/Gnar/extra",
                "GET /api/v1/coach/metrics","POST /api/v1/coach/agent/evaluate","GET /api/v1/new")) {
            var request = session("alice");
            request.setMethod(route.split(" ")[0]);
            request.setRequestURI(route.split(" ")[1]);
            var response = new MockHttpServletResponse();
            var chain = new MockFilterChain();
            filter.doFilter(request,response,chain);
            boolean allowed = route.equals("GET /api/v1/catalog") || route.equals("GET /api/v1/heroes/Gnar");
            assertEquals(allowed ? 200 : 403,response.getStatus(),route);
            assertEquals(allowed,chain.getRequest()!=null,route);
        }
    }

    @Test void isolateSnapshotsAndJobReceipts() throws Exception {
        var store = new AccountStore(new MockEnvironment().withProperty("RIFTMIND_ACCOUNTS_DIR",dir.toString()));
        var filter = new AccountGate(store);
        var a = session("alice");
        var b = session("bob");
        filter.doFilter(a,new MockHttpServletResponse(),new MockFilterChain());
        filter.doFilter(b,new MockHttpServletResponse(),new MockFilterChain());
        assertNotEquals(AccountGate.backupPath(a),AccountGate.backupPath(b));
        UUID receipt = UUID.randomUUID();
        assertNotEquals(AccountGate.jobId(a,receipt),AccountGate.jobId(b,receipt));
        AccountGate.rememberSnapshot(a,"snapshot");
        AccountGate.requireSnapshot(a,"snapshot");
        assertThrows(ResponseStatusException.class,()->AccountGate.requireSnapshot(b,"snapshot"));
        var forged = session("alice");
        forged.removeHeader("Origin");
        var response = new MockHttpServletResponse();
        filter.doFilter(forged,response,new MockFilterChain());
        assertEquals(403,response.getStatus());
    }
}

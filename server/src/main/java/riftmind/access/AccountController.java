package riftmind.access;

import jakarta.servlet.http.HttpServletRequest;
import java.io.*;
import java.security.GeneralSecurityException;
import java.sql.SQLException;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;
import static java.nio.charset.StandardCharsets.UTF_8;
import static riftmind.access.AccountGate.*;

@RestController
@Profile("accounts")
final class AccountController {
    private final AccountStore store;
    private final DailyQuota quota;
    private final String app, signIn;
    private final JsonMapper json = JsonMapper.builder().build();
    private final Deque<Long> attempts = new ArrayDeque<>();
    private static final int MAX_BYTES = 4 * 1024 * 1024;

    AccountController(AccountStore store,DailyQuota quota) throws IOException {
        this.quota = quota;
        this.store = store;
        app = new ClassPathResource("static/index.html").getContentAsString(UTF_8);
        signIn = new ClassPathResource("login.html").getContentAsString(UTF_8);
        if (!app.contains("<head>")) throw new IOException("Invalid app bundle");
    }

    @GetMapping(value={"/","/index.html"}, produces="text/html;charset=UTF-8")
    String home(HttpServletRequest request) throws SQLException {
        var login = (Login) request.getAttribute(LOGIN);
        if (login == null) return signIn;
        var state = store.read(login.user());
        var data = Map.of("name",login.user().name(),"nonce",login.nonce(),"version",state.version(),"data",state.data());
        var content = Base64.getEncoder().encodeToString(json.writeValueAsBytes(data));
        return app.replaceFirst("<head>", "<head><meta name=\"riftmind-account\" content=\"" + content + "\">");
    }

    // One process-wide bound also limits parallel password hashing and arbitrary names.
    private synchronized boolean admit() {
        long now = System.nanoTime();
        while (!attempts.isEmpty() && now - attempts.peekFirst() >= 60_000_000_000L) attempts.removeFirst();
        if (attempts.size() >= 20) return false;
        attempts.addLast(now);
        return true;
    }

    @PostMapping(value="/account/login", consumes="application/x-www-form-urlencoded")
    ResponseEntity<Void> login(HttpServletRequest request, @RequestParam("name") String raw,
            @RequestParam("password") String password, @RequestParam("action") String action,
            @RequestParam(value="invite",defaultValue="") String invite)
            throws SQLException, GeneralSecurityException {
        if (request.getQueryString()!=null || request.getAttribute(LOGIN)!=null)
            return ResponseEntity.status(409).build();
        if (!admit()) return ResponseEntity.status(429).build();
        String name = raw.strip().toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9_]{3,32}") || password.isBlank() || password.length()<12 || password.length()>128)
            return ResponseEntity.badRequest().build();
        var user = switch (action) {
            case "login" -> store.login(name,password);
            case "register" -> store.register(name,password,invite);
            default -> null;
        };
        if (user == null) return ResponseEntity.status(401).build();
        var previous = request.getSession(false);
        if (previous != null) previous.invalidate();
        request.getSession(true).setAttribute(LOGIN,new Login(user,UUID.randomUUID().toString()));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/account/status")
    DailyQuota.Status status(HttpServletRequest request) throws SQLException {
        return quota.status(((Login)request.getAttribute(LOGIN)).user().id());
    }

    @PostMapping("/account/logout")
    void logout(HttpServletRequest request) { request.getSession(false).invalidate(); }

    @PostMapping(value="/account/state", consumes="application/json")
    ResponseEntity<Void> save(HttpServletRequest request, @RequestHeader("X-Revision") long version)
            throws IOException, SQLException {
        var bytes = request.getInputStream().readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) return ResponseEntity.status(413).build();
        String data = new String(bytes,UTF_8);
        try {
            var root = json.readTree(data);
            if (!root.isObject() || root.size()>1000 || version<0) return ResponseEntity.badRequest().build();
            for (String key : root.propertyNames())
                if (!key.startsWith("rm.") || key.length()>256 || !root.get(key).isString())
                    return ResponseEntity.badRequest().build();
            data = json.writeValueAsString(root);
        } catch (RuntimeException invalid) { return ResponseEntity.badRequest().build(); }
        var login = (Login)request.getAttribute(LOGIN);
        return ResponseEntity.status(store.save(login.user(),new AccountStore.State(version,data)) ? 204 : 409).build();
    }
}

package riftmind.access;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import static java.nio.charset.StandardCharsets.UTF_8;

@Component
@Profile("accounts")
@Order(0)
public final class AccountGate extends OncePerRequestFilter {
    record Login(AccountStore.User user, String nonce, Deque<String> snapshots) {
        Login(AccountStore.User user, String nonce) { this(user,nonce,new ArrayDeque<>()); }
        synchronized void remember(String id) {
            if (snapshots.size()>=100) snapshots.removeFirst();
            snapshots.addLast(id);
        }
        synchronized boolean owns(String id) { return snapshots.contains(id); }
    }

    public static void rememberSnapshot(HttpServletRequest request, String id) {
        var login = (Login)request.getAttribute(LOGIN);
        if (login != null) login.remember(id);
    }

    public static void requireSnapshot(HttpServletRequest request, String id) {
        var login = (Login)request.getAttribute(LOGIN);
        if (login != null && !login.owns(id))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
    }

    static final String LOGIN = Login.class.getName();
    private static final String BACKUP = LOGIN + ".backup";
    private final AccountStore store;
    private static final Set<String> ROUTES = Set.of(
        "/account/status", "/account/logout", "/account/state", "/api/v1/training/backup",
        "/api/v1/capabilities", "/api/v1/catalog", "/api/v1/heroes", "/api/v1/matchups",
        "/api/v1/draft", "/api/v1/draft/brief", "/api/v1/draft/analysis", "/api/v1/battle-card",
        "/api/v1/knowledge", "/api/v1/riot/history", "/api/v1/riot/review", "/api/v1/deepseek",
        "/api/v1/coach", "/api/v1/coach/review", "/api/v1/coach/follow-up", "/api/v1/coach/agent",
        "/api/v1/coach/agent/jobs", "/api/v1/coach/agent/jobs/mode", "/api/v1/coach/agent/jobs/read",
        "/api/v1/coach/agent/jobs/cancel");

    AccountGate(AccountStore store) { this.store = store; }

    public static Vault vault(HttpServletRequest request) {
        var login = (Login)request.getAttribute(LOGIN);
        return login == null ? null : login.user().vault();
    }

    public static String backupPath(HttpServletRequest request) {
        return (String) request.getAttribute(BACKUP);
    }

    public static UUID jobId(HttpServletRequest request, UUID id) {
        var login = (Login) request.getAttribute(LOGIN);
        return login == null || id == null ? id :
            UUID.nameUUIDFromBytes((login.user().id() + "/" + id).getBytes(UTF_8));
    }

    @Override protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        res.setHeader("Cache-Control","no-store");
        res.setHeader("X-Frame-Options","DENY");
        res.setHeader("Referrer-Policy","same-origin");
        var host = "127.0.0.1:" + req.getLocalPort();
        var origin = req.getHeader("Origin");
        boolean get = req.getMethod().equals("GET");
        if (!"127.0.0.1".equals(req.getRemoteAddr()) || !host.equals(req.getHeader("Host"))
                || ((!get || origin != null) && !("http://" + host).equals(origin))
                || "cross-site".equals(req.getHeader("Sec-Fetch-Site"))) {
            res.setStatus(403);
            return;
        }
        String path = req.getRequestURI();
        boolean home = get && (path.equals("/") || path.equals("/index.html"));
        boolean auth = req.getMethod().equals("POST") && path.equals("/account/login")
            && "1".equals(req.getHeader("X-RiftMind-Login"));
        var session = req.getSession(false);
        var login = session == null ? null : (Login)session.getAttribute(LOGIN);
        if (!home && !auth) {
            // A previous tab must never write using the next user's cookie.
            if (login == null || !login.nonce().equals(req.getHeader("X-RiftMind-Session"))) {
                res.setStatus(401);
                return;
            }
            if (!ROUTES.contains(path) && !path.matches("/api/v1/heroes/[A-Za-z0-9]+")) {
                res.setStatus(403);
                return;
            }
            req.setAttribute(BACKUP, store.backup(login.user()));
        }
        if (login != null) req.setAttribute(LOGIN,login);
        try (var scope=DailyQuota.bind(login==null ? null : login.user().id())) {
            chain.doFilter(req,res);
        }
    }
}

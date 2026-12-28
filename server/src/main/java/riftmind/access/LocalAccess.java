package riftmind.access;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Shared local password. Never used as a player identity. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
final class LocalAccess extends OncePerRequestFilter {
    private final byte[] credentials;

    LocalAccess(Environment env) {
        String token = env.getProperty("RIFTMIND_LOCAL_TOKEN");
        if (token == null && env.matchesProfiles("ops"))
            throw new IllegalArgumentException("ops 模式要求设置 RIFTMIND_LOCAL_TOKEN");
        if (token == null) {
            credentials = null;
            return;
        }
        if (!token.matches("[!-~]{24,256}"))
            throw new IllegalArgumentException("RIFTMIND_LOCAL_TOKEN 需要 24 至 256 个非空格可打印 ASCII 字符");
        credentials = Base64.getEncoder().encode(("riftmind:" + token).getBytes(StandardCharsets.US_ASCII));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (credentials != null) {
            response.setHeader("Cache-Control", "no-store");
            String host = "127.0.0.1:" + request.getLocalPort();
            String origin = request.getHeader("Origin");
            if (!"127.0.0.1".equals(request.getRemoteAddr()) || !host.equals(request.getHeader("Host"))
                    || (origin != null && !("http://" + host).equals(origin))
                    || "cross-site".equals(request.getHeader("Sec-Fetch-Site"))) {
                response.setStatus(403);
                return;
            }
            String header = request.getHeader("Authorization");
            if (header == null || !header.regionMatches(true, 0, "Basic ", 0, 6)
                    || !MessageDigest.isEqual(credentials, header.substring(6).getBytes(StandardCharsets.US_ASCII))) {
                response.setHeader("WWW-Authenticate", "Basic realm=\"RiftMind\"");
                response.setStatus(401);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}

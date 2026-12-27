package riftmind;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.FORBIDDEN;

final class CloudAccess {
    private CloudAccess() {}

    static void checkOrigin(HttpServletRequest request) {
        String host="127.0.0.1:"+request.getLocalPort();
        if (!host.equals(request.getHeader("Host")) || !("http://"+host).equals(request.getHeader("Origin"))
                || !"1".equals(request.getHeader("X-RiftMind-Cloud")))
            throw new ResponseStatusException(FORBIDDEN);
    }
}

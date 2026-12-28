package riftmind.access;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;

class LocalAccessTest {
    @Test void noPasswordIsOptionalOnlyOutsideOps() throws Exception {
        var env = new MockEnvironment();
        var chain = new MockFilterChain();
        new LocalAccess(env).doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest());
        env.setActiveProfiles("ops");
        assertThrows(IllegalArgumentException.class, () -> new LocalAccess(env));
        for (String bad : new String[]{"", "short", "has spaces even if it is long enough"})
            assertThrows(IllegalArgumentException.class, () -> new LocalAccess(env.withProperty("RIFTMIND_LOCAL_TOKEN",bad)));
    }

    @Test void rejectNonLocalRequestsBeforeChallenge() throws Exception {
        var filter = new LocalAccess(new MockEnvironment().withProperty("RIFTMIND_LOCAL_TOKEN","a".repeat(32)));
        for (String error : new String[]{"host", "remote", "site"}) {
            var req = new MockHttpServletRequest();
            req.setLocalPort(8098);
            req.setRemoteAddr(error.equals("remote") ? "192.0.2.1" : "127.0.0.1");
            req.addHeader("Host", error.equals("host") ? "example.org" : "127.0.0.1:8098");
            if (error.equals("site")) req.addHeader("Sec-Fetch-Site", "cross-site");
            var res = new MockHttpServletResponse();
            var chain = new MockFilterChain();
            filter.doFilter(req, res, chain);
            assertEquals(403, res.getStatus());
            assertNull(chain.getRequest());
        }
    }
}

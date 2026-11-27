package com.barabar.security;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The per-address limits when the application sits behind a configured reverse proxy:
 * each real client is counted separately, one client is still limited, and a request that
 * did not come through the proxy is not believed.
 */
@TestPropertySource(properties = "barabar.security.trusted-proxies=172.18.0.5")
class TrustedProxyTest extends IntegrationTest {

    private static final String PROXY = "172.18.0.5";

    private ResultActions attempt(int n, String peer, String forwardedFor) throws Exception {
        return mvc.perform(ForwardedAddressTest.from(
                postJson("/api/v1/auth/login", json("{'email':'nobody%d@example.com','password':'wrong password 1'}", n)),
                peer, forwardedFor));
    }

    @Test
    void eachRealClientBehindTheProxyHasItsOwnAllowance() throws Exception {
        // 40 different people share the proxy's connection address; nobody is refused.
        for (int i = 0; i < 40; i++) {
            attempt(i, PROXY, "198.51.100." + i).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void oneClientIsStillLimitedAndCannotHideBehindWhatItTypedIntoTheHeader() throws Exception {
        // The proxy appends the real address; the client varies the part it controls.
        for (int i = 0; i < 30; i++) {
            attempt(i, PROXY, "10.9.8." + i + ", 203.0.113.9").andExpect(status().isUnauthorized());
        }
        attempt(30, PROXY, "10.9.8.77, 203.0.113.9").andExpect(status().isTooManyRequests());
    }

    @Test
    void aRequestThatDidNotComeThroughTheProxyIsNotBelieved() throws Exception {
        for (int i = 0; i < 30; i++) {
            attempt(i, "203.0.113.9", "198.51.100." + i).andExpect(status().isUnauthorized());
        }
        attempt(30, "203.0.113.9", "198.51.100.200").andExpect(status().isTooManyRequests());
        // Not even from the address next door to the proxy.
        rateLimiter.reset();
        for (int i = 0; i < 30; i++) {
            attempt(i, "172.18.0.6", "198.51.100." + i).andExpect(status().isUnauthorized());
        }
        attempt(30, "172.18.0.6", "198.51.100.200").andExpect(status().isTooManyRequests());
    }
}

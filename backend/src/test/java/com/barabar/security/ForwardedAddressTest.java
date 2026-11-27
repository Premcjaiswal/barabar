package com.barabar.security;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The per-address limits through the whole application, with no proxy configured (the
 * default): a client cannot escape them by claiming another address in a header.
 * The allowances are 30 log-in attempts a minute and 20 sign-ups an hour per address.
 */
class ForwardedAddressTest extends IntegrationTest {

    static MockHttpServletRequestBuilder from(MockHttpServletRequestBuilder request, String peer, String forwardedFor) {
        MockHttpServletRequestBuilder withPeer = request.with(r -> {
            r.setRemoteAddr(peer);
            return r;
        });
        return forwardedFor == null ? withPeer : withPeer.header("X-Forwarded-For", forwardedFor);
    }

    /** A wrong-password log-in for a different account each time, so only the per-address limit can apply. */
    private ResultActions attempt(int n, String peer, String forwardedFor) throws Exception {
        return mvc.perform(from(
                postJson("/api/v1/auth/login", json("{'email':'nobody%d@example.com','password':'wrong password 1'}", n)),
                peer, forwardedFor));
    }

    @Test
    void claimingADifferentAddressEachTimeDoesNotEscapeTheLoginLimit() throws Exception {
        for (int i = 0; i < 30; i++) {
            attempt(i, "203.0.113.9", "198.51.100." + i).andExpect(status().isUnauthorized());
        }
        attempt(30, "203.0.113.9", "198.51.100.200").andExpect(status().isTooManyRequests());
        // Someone connecting from a different address is unaffected.
        attempt(31, "203.0.113.10", null).andExpect(status().isUnauthorized());
    }

    @Test
    void theSameIsTrueFromThisMachineItselfAndFromAPrivateNetwork() throws Exception {
        // Addresses that a careless default would treat as "internal" get no special trust either.
        for (String peer : new String[] {"127.0.0.1", "10.0.0.7", "192.168.1.20", "172.18.0.5"}) {
            rateLimiter.reset();
            for (int i = 0; i < 30; i++) {
                attempt(i, peer, "198.51.100." + i).andExpect(status().isUnauthorized());
            }
            attempt(30, peer, "198.51.100.200").andExpect(status().isTooManyRequests());
        }
    }

    @Test
    void signingUpIsLimitedPerConnectionWhateverTheHeaderSays() throws Exception {
        for (int i = 0; i <= 20; i++) {
            mvc.perform(from(
                            postJson("/api/v1/auth/register", json(
                                    "{'name':'Person','email':'person%d@example.com','password':'%s'}", i, PASSWORD)),
                            "203.0.113.9", "198.51.100." + i))
                    .andExpect(i < 20 ? status().isCreated() : status().isTooManyRequests());
        }
    }
}

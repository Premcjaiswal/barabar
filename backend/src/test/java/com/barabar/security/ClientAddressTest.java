package com.barabar.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.barabar.config.AppProperties;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

/** Which address a request is counted against, and who is allowed to say so. */
class ClientAddressTest {

    private static final String PROXY = "172.18.0.5";
    private static final String CLIENT = "203.0.113.9";

    private static ClientAddress trusting(String... proxies) {
        var auth = new AppProperties.Auth("x".repeat(48), Duration.ofMinutes(15), Duration.ofDays(30), true, 4, "");
        return new ClientAddress(new AppProperties(
                "http://localhost:5173", auth, new AppProperties.Mail(AppProperties.Mail.Mode.LOG, "x@y.z"),
                new AppProperties.Security(List.of(proxies))));
    }

    private static MockHttpServletRequest from(String peer, String... forwardedFor) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(peer);
        for (String value : forwardedFor) {
            request.addHeader("X-Forwarded-For", value);
        }
        return request;
    }

    @Nested
    class WithNothingTrusted {

        private final ClientAddress address = trusting();

        @Test
        void theConnectionIsTheOnlyTruth() {
            assertThat(address.of(from(CLIENT))).isEqualTo(CLIENT);
        }

        @Test
        void aForwardedHeaderFromAnyClientIsIgnored() {
            assertThat(address.of(from(CLIENT, "198.51.100.1"))).isEqualTo(CLIENT);
            assertThat(address.of(from("127.0.0.1", "198.51.100.1"))).isEqualTo("127.0.0.1");
            assertThat(address.of(from("10.0.0.7", "198.51.100.1, 10.0.0.1"))).isEqualTo("10.0.0.7");
        }

        @Test
        void theOtherForwardingHeadersChangeNothing() {
            MockHttpServletRequest request = from(CLIENT);
            request.addHeader("Forwarded", "for=198.51.100.1");
            request.addHeader("X-Real-IP", "198.51.100.1");
            request.addHeader("X-Client-IP", "198.51.100.1");
            request.addHeader("True-Client-IP", "198.51.100.1");
            assertThat(address.of(request)).isEqualTo(CLIENT);
        }
    }

    @Nested
    class BehindATrustedProxy {

        private final ClientAddress address = trusting(PROXY);

        @Test
        void theAddressTheProxyReportsIsUsed() {
            assertThat(address.of(from(PROXY, CLIENT))).isEqualTo(CLIENT);
        }

        @Test
        void aDirectRequestStillCannotSpoofEvenThoughAProxyIsConfigured() {
            // The connection is not from the proxy, so the header is the client's own invention.
            assertThat(address.of(from(CLIENT, "198.51.100.1"))).isEqualTo(CLIENT);
            assertThat(address.of(from("172.18.0.6", "198.51.100.1"))).isEqualTo("172.18.0.6");
        }

        @Test
        void whatTheClientTypedIntoTheHeaderIsNeverReached() {
            // A proxy that appends: the client sent "198.51.100.1", the proxy added the real address after it.
            assertThat(address.of(from(PROXY, "198.51.100.1, " + CLIENT))).isEqualTo(CLIENT);
            assertThat(address.of(from(PROXY, "198.51.100.1", CLIENT))).isEqualTo(CLIENT);
            assertThat(address.of(from(PROXY, PROXY + ", 198.51.100.1, " + CLIENT))).isEqualTo(CLIENT);
        }

        @Test
        void withoutAHeaderTheProxyItselfIsTheAddress() {
            assertThat(address.of(from(PROXY))).isEqualTo(PROXY);
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "unknown", "example.com", "999.1.1.1", "1.2.3", "<script>", "198.51.100.1:8080", "' OR 1=1"})
        void aHeaderThatIsNotAnAddressFallsBackToTheProxyAndNeverLooksAnythingUp(String rubbish) {
            assertThat(address.of(from(PROXY, rubbish))).isEqualTo(PROXY);
            // Rubbish to the left of a real entry does not matter; rubbish to the right of it stops the search.
            assertThat(address.of(from(PROXY, rubbish + ", " + CLIENT))).isEqualTo(CLIENT);
            assertThat(address.of(from(PROXY, CLIENT + ", " + rubbish))).isEqualTo(PROXY);
        }
    }

    @Nested
    class RangesAndChains {

        @Test
        void aRangeTrustsEveryAddressInItAndNoneOutside() {
            ClientAddress address = trusting("172.18.0.0/16");
            assertThat(address.of(from("172.18.200.3", CLIENT))).isEqualTo(CLIENT);
            assertThat(address.of(from("172.19.0.1", CLIENT))).isEqualTo("172.19.0.1");

            ClientAddress odd = trusting("10.1.2.128/25");
            assertThat(odd.of(from("10.1.2.129", CLIENT))).isEqualTo(CLIENT);
            assertThat(odd.of(from("10.1.2.127", CLIENT))).isEqualTo("10.1.2.127");
        }

        @Test
        void severalOfOurOwnProxiesInARowAreAllSkipped() {
            ClientAddress address = trusting("172.18.0.0/16", "10.0.0.1");
            assertThat(address.of(from("172.18.0.5", CLIENT + ", 10.0.0.1, 172.18.0.9"))).isEqualTo(CLIENT);
            // If every entry is ours, the furthest one is the best answer there is.
            assertThat(address.of(from("172.18.0.5", "10.0.0.1, 172.18.0.9"))).isEqualTo("10.0.0.1");
        }

        @Test
        void ipv6WorksAndEquivalentSpellingsShareOneCounter() {
            ClientAddress address = trusting("::1", "fd00::/8");
            assertThat(address.of(from("0:0:0:0:0:0:0:1", "2001:db8::7"))).isEqualTo("2001:db8:0:0:0:0:0:7");
            assertThat(address.of(from("::1", "2001:DB8:0:0:0:0:0:7"))).isEqualTo("2001:db8:0:0:0:0:0:7");
            assertThat(address.of(from("fd12:3456::1", CLIENT))).isEqualTo(CLIENT);
            assertThat(address.of(from("fe80::1", CLIENT))).isEqualTo("fe80::1");
            // An IPv4 range does not match an IPv6 peer, and the other way round.
            assertThat(trusting("10.0.0.0/8").of(from("::1", CLIENT))).isEqualTo("::1");
        }

        @Test
        void blankEntriesAreIgnored() {
            assertThat(trusting("", "  ").of(from(PROXY, CLIENT))).isEqualTo(PROXY);
            assertThat(trusting(" " + PROXY + " ").of(from(PROXY, CLIENT))).isEqualTo(CLIENT);
        }

        @ParameterizedTest
        @ValueSource(strings = {"proxy.internal", "10.0.0.0/33", "10.0.0.0/-1", "10.0.0.0/x", "300.1.1.1", "10.0.0", "0.0.0.0/0", "::/0", "*"})
        void aMistypedOrAllEmbracingEntryStopsTheApplicationAtStartup(String entry) {
            assertThatThrownBy(() -> trusting(entry))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("trusted-proxies");
        }
    }
}

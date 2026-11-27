package com.barabar.security;

import com.barabar.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Works out which network address a request really came from, for the per-address rate
 * limits (docs/ARCHITECTURE.md section 6.5).
 *
 * The rule is simple and strict. The address of whoever opened the connection is the truth.
 * The {@code X-Forwarded-For} header is read only when that connection came from a reverse
 * proxy listed in {@code barabar.security.trusted-proxies}; from anyone else it is ignored,
 * so a client talking to the application directly cannot claim to be someone else. Nothing
 * is trusted by default.
 *
 * Behind a trusted proxy the header is read from the right, the end the proxy itself wrote,
 * skipping further trusted proxies, and the first address that is not ours is the client.
 * Anything a client typed into the header sits further left and is never reached.
 */
@Component
public class ClientAddress {

    private static final Logger log = LoggerFactory.getLogger(ClientAddress.class);

    /** Only literal addresses are ever parsed, so a header can never cause a DNS lookup. */
    private static final Pattern IPV4 = Pattern.compile("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})");
    private static final Pattern IPV6 = Pattern.compile("[0-9a-fA-F:.]{2,45}");

    /** One trusted address or range: the network's bytes and how many leading bits must match. */
    private record Range(byte[] network, int prefixBits) {

        boolean contains(byte[] address) {
            if (address.length != network.length) {
                return false;
            }
            for (int bit = 0; bit < prefixBits; bit++) {
                int mask = 0x80 >> (bit % 8);
                if ((address[bit / 8] & mask) != (network[bit / 8] & mask)) {
                    return false;
                }
            }
            return true;
        }
    }

    private final List<Range> trusted;

    public ClientAddress(AppProperties properties) {
        List<Range> ranges = new ArrayList<>();
        for (String entry : properties.security().trustedProxies()) {
            if (entry != null && !entry.isBlank()) {
                ranges.add(parseRange(entry.trim()));
            }
        }
        this.trusted = Collections.unmodifiableList(ranges);
        if (trusted.isEmpty()) {
            log.info("No trusted proxies configured: X-Forwarded-For is ignored and every request is"
                    + " counted against the address it connected from.");
        } else {
            log.info("Forwarded addresses are accepted from {} trusted proxy range(s) only.", trusted.size());
        }
    }

    /** The address to count this request against. */
    public String of(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        byte[] peerBytes = parse(peer);
        if (peerBytes == null || !isTrusted(peerBytes)) {
            return peer;
        }
        // Several header lines are equivalent to one comma-separated line, in order.
        List<String> hops = new ArrayList<>();
        var lines = request.getHeaders("X-Forwarded-For");
        while (lines != null && lines.hasMoreElements()) {
            // The -1 keeps empty entries, so a trailing comma counts as an entry that is not an address.
            for (String hop : lines.nextElement().split(",", -1)) {
                hops.add(hop.trim());
            }
        }
        String nearest = peer;
        for (int i = hops.size() - 1; i >= 0; i--) {
            byte[] hop = parse(hops.get(i));
            if (hop == null) {
                // Not an address at all: stop at the last one we could vouch for.
                return nearest;
            }
            String canonical = canonical(hop);
            if (!isTrusted(hop)) {
                return canonical;
            }
            nearest = canonical;
        }
        return nearest;
    }

    private boolean isTrusted(byte[] address) {
        for (Range range : trusted) {
            if (range.contains(address)) {
                return true;
            }
        }
        return false;
    }

    /** "10.0.0.5", "172.18.0.0/16", "::1" or "fd00::/8". Anything else stops the application at startup. */
    private static Range parseRange(String entry) {
        int slash = entry.indexOf('/');
        byte[] network = parse(slash < 0 ? entry : entry.substring(0, slash));
        if (network == null) {
            throw new IllegalArgumentException(
                    "barabar.security.trusted-proxies: \"" + entry + "\" is not an IP address or CIDR range.");
        }
        int bits = network.length * 8;
        if (slash >= 0) {
            try {
                bits = Integer.parseInt(entry.substring(slash + 1));
            } catch (NumberFormatException e) {
                bits = -1;
            }
            if (bits < 0 || bits > network.length * 8) {
                throw new IllegalArgumentException(
                        "barabar.security.trusted-proxies: \"" + entry + "\" has an invalid prefix length.");
            }
            if (bits == 0) {
                // A range that matches everyone would hand address spoofing back to every client.
                throw new IllegalArgumentException(
                        "barabar.security.trusted-proxies: \"" + entry + "\" would trust every address. List the proxy itself.");
            }
        }
        return new Range(network, bits);
    }

    /** The bytes of a literal IPv4 or IPv6 address, or null if the text is not one. Never resolves names. */
    private static byte[] parse(String text) {
        if (text == null) {
            return null;
        }
        var v4 = IPV4.matcher(text);
        if (v4.matches()) {
            byte[] bytes = new byte[4];
            for (int i = 0; i < 4; i++) {
                int part = Integer.parseInt(v4.group(i + 1));
                if (part > 255) {
                    return null;
                }
                bytes[i] = (byte) part;
            }
            return bytes;
        }
        if (text.indexOf(':') >= 0 && IPV6.matcher(text).matches()) {
            try {
                // In square brackets Java only checks the format and never asks DNS, whatever the text is.
                // An IPv4-mapped IPv6 address (::ffff:1.2.3.4) comes back as its four IPv4 bytes, which is what we want.
                return InetAddress.getByName("[" + text + "]").getAddress();
            } catch (UnknownHostException e) {
                return null;
            }
        }
        return null;
    }

    /** One spelling per address, so "::1" and "0:0:0:0:0:0:0:1" share a counter. */
    private static String canonical(byte[] address) {
        try {
            return InetAddress.getByAddress(address).getHostAddress();
        } catch (UnknownHostException e) {
            throw new IllegalStateException(e);
        }
    }
}

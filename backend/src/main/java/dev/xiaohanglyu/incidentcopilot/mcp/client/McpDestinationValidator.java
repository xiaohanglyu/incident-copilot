package dev.xiaohanglyu.incidentcopilot.mcp.client;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;

import dev.xiaohanglyu.incidentcopilot.mcp.config.McpProperties;
import org.springframework.security.util.matcher.InetAddressMatcher;
import org.springframework.security.util.matcher.InetAddressMatchers;
import org.springframework.stereotype.Component;

/**
 * Keeps connections away from this machine and private networks, so that a project owner
 * cannot use the backend to reach them.
 */
@Component
public class McpDestinationValidator {

    // Reserved ranges that Spring Security's list of internal addresses leaves out.
    private static final List<String> OTHER_RESERVED_ADDRESSES = List.of("0.0.0.0/8", "100.64.0.0/10",
            "192.0.0.0/24", "198.18.0.0/15", "224.0.0.0/4", "240.0.0.0/4", "2001::/32", "2002::/16", "ff00::/8");

    private static final InetAddressMatcher PUBLIC_ADDRESSES = InetAddressMatchers.matchExternal()
            .excludeAddresses(OTHER_RESERVED_ADDRESSES)
            .build();

    private final boolean allowPrivateDestinations;

    McpDestinationValidator(McpProperties properties) {
        this.allowPrivateDestinations = properties.allowPrivateDestinations();
    }

    /**
     * Whether a connection to this URL can be saved. Contacts nothing, so a host name that
     * leads to a private address is found only by {@link #isAllowed}.
     */
    public boolean isConfigurable(String url) {
        if (allowPrivateDestinations) {
            return true;
        }

        String host = URI.create(url).getHost().toLowerCase(Locale.ROOT);

        if (host.equals("localhost") || host.endsWith(".localhost")) {
            return false;
        }

        try {
            return PUBLIC_ADDRESSES.matches(InetAddress.ofLiteral(host));
        } catch (IllegalArgumentException exception) {
            return true;
        }
    }

    /**
     * Whether every address of the host may be contacted. The HTTP client looks the host up
     * again, usually in the JVM's cache, so this must be checked right before each request.
     */
    public boolean isAllowed(URI uri) throws UnknownHostException {
        if (allowPrivateDestinations) {
            return true;
        }

        for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
            if (!PUBLIC_ADDRESSES.matches(address)) {
                return false;
            }
        }
        return true;
    }
}

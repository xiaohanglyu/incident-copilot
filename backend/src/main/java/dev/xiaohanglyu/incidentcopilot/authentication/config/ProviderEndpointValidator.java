package dev.xiaohanglyu.incidentcopilot.authentication.config;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Checks a {@link ProviderEndpoint}. Public so the validation provider can create it.
 */
public class ProviderEndpointValidator implements ConstraintValidator<ProviderEndpoint, URI> {

    // Literal names only: resolving a host name here would contact the network.
    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");

    @Override
    public boolean isValid(URI uri, ConstraintValidatorContext context) {
        if (uri == null) {
            return true;
        }

        if (!uri.isAbsolute() || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getRawFragment() != null) {
            return false;
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);

        if (scheme.equals("https")) {
            return true;
        }
        return scheme.equals("http") && LOOPBACK_HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT));
    }
}

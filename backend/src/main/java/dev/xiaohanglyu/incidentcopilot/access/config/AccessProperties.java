package dev.xiaohanglyu.incidentcopilot.access.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Access management settings.
 *
 * @param bootstrapAdminSubject the OIDC subject, under the configured issuer, that becomes
 *        the first admin on sign-in; blank turns bootstrap off
 */
@ConfigurationProperties("incident-copilot.access")
public record AccessProperties(String bootstrapAdminSubject) {

    public boolean isBootstrapEnabled() {
        return bootstrapAdminSubject != null && !bootstrapAdminSubject.isBlank();
    }
}

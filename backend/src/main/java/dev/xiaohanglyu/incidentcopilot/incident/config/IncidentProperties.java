package dev.xiaohanglyu.incidentcopilot.incident.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Incident management settings.
 *
 * @param postmortemReviewRequired whether Close waits for a postmortem review of the
 *        current resolution. Review tooling arrives with feature 037; until then this
 *        stays false and a resolved incident can be closed directly. Set to true, Close
 *        is refused.
 */
@ConfigurationProperties("incident-copilot.incident")
public record IncidentProperties(boolean postmortemReviewRequired) {
}

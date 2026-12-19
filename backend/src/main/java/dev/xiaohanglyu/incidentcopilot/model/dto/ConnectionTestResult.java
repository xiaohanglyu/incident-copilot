package dev.xiaohanglyu.incidentcopilot.model.dto;

import java.time.Instant;
import java.util.List;

import dev.xiaohanglyu.incidentcopilot.model.domain.ConnectionOutcome;

/**
 * The result of one provider connection test. It is not stored.
 *
 * @param models every configured model of the provider, by ID
 */
public record ConnectionTestResult(String providerId, ConnectionOutcome outcome, Instant checkedAt, long durationMs,
        List<ModelListing> models) {

    /**
     * @param listed whether the provider's list holds the model's name; null unless the
     *        outcome is {@code CONNECTED}
     */
    public record ModelListing(String modelId, Boolean listed) {
    }
}

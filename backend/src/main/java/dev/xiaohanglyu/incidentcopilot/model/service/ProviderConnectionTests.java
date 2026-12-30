package dev.xiaohanglyu.incidentcopilot.model.service;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

import dev.xiaohanglyu.incidentcopilot.model.client.ProviderAnswer;
import dev.xiaohanglyu.incidentcopilot.model.client.ProviderModelLists;
import dev.xiaohanglyu.incidentcopilot.model.domain.ConnectionOutcome;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelProvider;
import dev.xiaohanglyu.incidentcopilot.model.dto.ConnectionTestResult;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Checks on an admin's request whether the backend can reach a provider. The result is
 * returned only: it is not stored and never changes the registry's availability.
 */
@Service
public class ProviderConnectionTests {

    private static final Logger log = LoggerFactory.getLogger(ProviderConnectionTests.class);

    private final ModelRegistry modelRegistry;
    private final ProviderModelLists providerModelLists;

    public ProviderConnectionTests(ModelRegistry modelRegistry, ProviderModelLists providerModelLists) {
        this.modelRegistry = modelRegistry;
        this.providerModelLists = providerModelLists;
    }

    public ConnectionTestResult test(String providerId) {
        ModelProvider provider = modelRegistry.findProvider(providerId).orElseThrow(ModelErrors::providerNotFound);

        if (!provider.isAvailable()) {
            throw ModelErrors.providerUnavailable();
        }

        if (!providerModelLists.isSupported(provider)) {
            throw ModelErrors.connectionTestNotSupported();
        }

        Instant checkedAt = Instant.now();
        long started = System.nanoTime();
        ProviderAnswer answer = providerModelLists.fetch(providerId);
        long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        logResult(providerId, answer, durationMs);

        boolean isConnected = answer.outcome() == ConnectionOutcome.CONNECTED;
        List<ConnectionTestResult.ModelListing> models = modelRegistry.modelsOf(providerId).stream()
                .map(model -> new ConnectionTestResult.ModelListing(model.id(),
                        isConnected ? answer.modelNames().contains(model.name()) : null))
                .toList();
        return new ConnectionTestResult(providerId, answer.outcome(), checkedAt, durationMs, models);
    }

    private static void logResult(String providerId, ProviderAnswer answer, long durationMs) {
        if (answer.outcome() == ConnectionOutcome.CONNECTED) {
            log.info("Provider connection test: provider={} outcome={} durationMs={}", providerId, answer.outcome(),
                    durationMs);
            return;
        }
        log.warn("Provider connection test: provider={} outcome={} durationMs={} cause={}", providerId,
                answer.outcome(), durationMs, answer.failure());
    }
}

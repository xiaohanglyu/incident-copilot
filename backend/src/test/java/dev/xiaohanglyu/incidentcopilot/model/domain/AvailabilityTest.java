package dev.xiaohanglyu.incidentcopilot.model.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class AvailabilityTest {

    @ParameterizedTest
    @NullSource
    void needsNoKeyWhenNoneIsDeclared(String apiKey) {
        assertThat(CredentialStatus.of(apiKey)).isEqualTo(CredentialStatus.NOT_REQUIRED);
    }

    @ParameterizedTest
    @ValueSource(strings = { "", " ", "\t\n" })
    void reportsADeclaredButEmptyKeyAsMissing(String apiKey) {
        assertThat(CredentialStatus.of(apiKey)).isEqualTo(CredentialStatus.MISSING);
    }

    @ParameterizedTest
    @ValueSource(strings = { "k", "sk-synthetic", " padded " })
    void reportsAnyOtherKeyAsConfigured(String apiKey) {
        assertThat(CredentialStatus.of(apiKey)).isEqualTo(CredentialStatus.CONFIGURED);
    }

    @ParameterizedTest
    @CsvSource({
            "true,  NOT_REQUIRED, true",
            "true,  CONFIGURED,   true",
            "true,  MISSING,      false",
            "false, NOT_REQUIRED, false",
            "false, CONFIGURED,   false",
            "false, MISSING,      false" })
    void makesAProviderAvailableWhenEnabledWithTheKeysItNeeds(boolean enabled, CredentialStatus status,
            boolean isAvailable) {
        assertThat(new ModelProvider("p", "P", "OPENAI_COMPATIBLE", enabled, status).isAvailable()).isEqualTo(isAvailable);
    }

    @ParameterizedTest
    @CsvSource({
            "true,  true,  CONFIGURED,   true",
            "true,  true,  NOT_REQUIRED, true",
            "false, true,  CONFIGURED,   false",
            "true,  false, CONFIGURED,   false",
            "true,  true,  MISSING,      false",
            "false, false, MISSING,      false" })
    void makesAModelAvailableOnlyWhenItAndItsProviderAre(boolean modelEnabled, boolean providerEnabled,
            CredentialStatus status, boolean isAvailable) {
        ModelProvider provider = new ModelProvider("p", "P", "OPENAI_COMPATIBLE", providerEnabled, status);
        ModelDefinition model = new ModelDefinition("m", provider, "name", "Name", 10, 5, "tokenizer", modelEnabled);

        assertThat(model.isAvailable()).isEqualTo(isAvailable);
    }
}

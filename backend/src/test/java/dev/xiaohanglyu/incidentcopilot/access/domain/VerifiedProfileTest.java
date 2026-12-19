package dev.xiaohanglyu.incidentcopilot.access.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class VerifiedProfileTest {

    private static final String ISSUER = "https://idp.example.com/realms/incident-copilot";

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    void rejectsAMissingOrBlankIssuer(String issuer) {
        assertThatIllegalArgumentException().isThrownBy(() -> new VerifiedProfile(issuer, "subject", null, null));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    void rejectsAMissingOrBlankSubject(String subject) {
        assertThatIllegalArgumentException().isThrownBy(() -> new VerifiedProfile(ISSUER, subject, null, null));
    }

    @Test
    void treatsBlankProfileClaimsAsNotSupplied() {
        VerifiedProfile profile = new VerifiedProfile(ISSUER, "subject", "  ", "");

        assertThat(profile.displayName()).isNull();
        assertThat(profile.email()).isNull();
    }

    @Test
    void keepsSuppliedValuesExactly() {
        VerifiedProfile profile = new VerifiedProfile(ISSUER, " subject ", "Alice Chen", "alice@example.com");

        assertThat(profile.subject()).isEqualTo(" subject ");
        assertThat(profile.displayName()).isEqualTo("Alice Chen");
        assertThat(profile.email()).isEqualTo("alice@example.com");
    }
}

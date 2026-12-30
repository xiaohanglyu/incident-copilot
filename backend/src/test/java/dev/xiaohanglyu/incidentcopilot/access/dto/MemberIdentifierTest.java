package dev.xiaohanglyu.incidentcopilot.access.dto;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The identifier of a member to add, spec 003-001: exactly one of email and user ID.
 */
class MemberIdentifierTest {

    private static final String USER_ID = "550e8400-e29b-41d4-a716-446655440000";

    @Test
    void acceptsAUserId() {
        assertThat(MemberIdentifier.of(null, USER_ID))
                .isEqualTo(new MemberIdentifier.UserIdIdentifier(UUID.fromString(USER_ID)));
    }

    @Test
    void acceptsAnUppercaseUserIdWithSurroundingSpaces() {
        assertThat(MemberIdentifier.of(null, "  " + USER_ID.toUpperCase() + " "))
                .isEqualTo(new MemberIdentifier.UserIdIdentifier(UUID.fromString(USER_ID)));
    }

    @Test
    void trimsAnEmailAndKeepsItsCaseForTheLookup() {
        assertThat(MemberIdentifier.of("  Alex@Example.COM\t", null))
                .isEqualTo(new MemberIdentifier.EmailIdentifier("Alex@Example.COM"));
    }

    @Test
    void acceptsAnEmailOfExactly320Characters() {
        String email = "a".repeat(308) + "@example.com";

        assertThat(email).hasSize(320);
        assertThat(MemberIdentifier.of(email, null)).isEqualTo(new MemberIdentifier.EmailIdentifier(email));
    }

    @Test
    void rejectsAnEmailOf321Characters() {
        assertInvalid("a".repeat(309) + "@example.com", null);
    }

    @Test
    void rejectsBothIdentifiers() {
        assertInvalid("alex@example.com", USER_ID);
    }

    @Test
    void rejectsNeitherIdentifier() {
        assertInvalid(null, null);
    }

    @Test
    void countsABlankEmailAsPresentSoItCannotAccompanyAUserId() {
        assertInvalid("", USER_ID);
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "   ", "alex", "alex@", "@example.com", "alex@@example.com", "a@b@example.com",
            "alex smith@example.com", "alex@exa mple.com" })
    void rejectsABlankOrMalformedEmail(String email) {
        assertInvalid(email, null);
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "  ", "not-a-uuid", "1-2-3-4-5", "550e8400e29b41d4a716446655440000",
            "550e8400-e29b-41d4-a716-44665544000g" })
    void rejectsABlankOrMalformedUserId(String userId) {
        assertInvalid(null, userId);
    }

    private static void assertInvalid(String email, String userId) {
        assertThatThrownBy(() -> MemberIdentifier.of(email, userId))
                .isInstanceOfSatisfying(ApiException.class, exception -> {
                    assertThat(exception.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(exception.code()).isEqualTo("INVALID_REQUEST");
                });
    }
}

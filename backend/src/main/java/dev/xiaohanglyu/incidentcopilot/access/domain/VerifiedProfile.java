package dev.xiaohanglyu.incidentcopilot.access.domain;

/**
 * The identity and profile claims of a user whose sign-in tokens passed validation.
 *
 * <p>{@code issuer} and {@code subject} together identify the external identity and are
 * required. The profile claims are optional: a blank one counts as not supplied.
 */
public record VerifiedProfile(String issuer, String subject, String displayName, String email) {

    public VerifiedProfile {
        if (isBlank(issuer) || isBlank(subject)) {
            throw new IllegalArgumentException("A verified profile needs a non-blank issuer and subject");
        }
        displayName = isBlank(displayName) ? null : displayName;
        email = isBlank(email) ? null : email;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}

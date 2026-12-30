package dev.xiaohanglyu.incidentcopilot.access.dto;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;

/**
 * How a request names the user to add: an exact email address or a local user ID.
 */
public sealed interface MemberIdentifier {

    int MAX_EMAIL_LENGTH = 320;

    /**
     * A trimmed address, compared with stored emails ignoring case.
     */
    record EmailIdentifier(String email) implements MemberIdentifier {
    }

    record UserIdIdentifier(UUID userId) implements MemberIdentifier {
    }

    /**
     * Exactly one of the two, checked without looking anything up.
     */
    static MemberIdentifier of(String email, String userId) {
        if ((email == null) == (userId == null)) {
            throw ApiException.invalidRequest("Send exactly one of email and userId.");
        }

        if (userId != null) {
            return new UserIdIdentifier(parseUserId(userId));
        }
        return new EmailIdentifier(normalizeEmail(email));
    }

    private static UUID parseUserId(String value) {
        String trimmed = value.strip();
        try {
            UUID userId = UUID.fromString(trimmed);

            // UUID.fromString accepts short forms such as "1-2-3-4-5"; only the canonical one is a user ID.
            if (userId.toString().equalsIgnoreCase(trimmed)) {
                return userId;
            }
        } catch (IllegalArgumentException exception) {
            // Reported below.
        }
        throw ApiException.invalidRequest("userId must be a user UUID.");
    }

    private static String normalizeEmail(String value) {
        String email = value.strip();

        if (email.isEmpty()) {
            throw ApiException.invalidRequest("email must not be blank.");
        }

        if (email.length() > MAX_EMAIL_LENGTH) {
            throw ApiException.invalidRequest("email must be at most " + MAX_EMAIL_LENGTH + " characters.");
        }
        int at = email.indexOf('@');
        boolean isWellFormed = at > 0 && at == email.lastIndexOf('@') && at < email.length() - 1
                && email.codePoints().noneMatch(Character::isWhitespace);

        if (!isWellFormed) {
            throw ApiException.invalidRequest("email must be a complete email address.");
        }
        return email;
    }
}

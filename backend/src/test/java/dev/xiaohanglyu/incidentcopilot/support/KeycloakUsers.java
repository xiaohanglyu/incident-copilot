package dev.xiaohanglyu.incidentcopilot.support;

import java.util.List;
import java.util.UUID;

import dasniko.testcontainers.keycloak.KeycloakContainer;
import jakarta.ws.rs.core.Response;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

/** Creates and edits users in the test realm through Keycloak's admin API. */
public final class KeycloakUsers {

    public static final String PASSWORD = "user-password";

    private final RealmResource realm;

    public KeycloakUsers(KeycloakContainer keycloak) {
        this.realm = keycloak.getKeycloakAdminClient().realm(AuthenticationContainers.REALM);
    }

    /** Creates a user with a unique username and {@link #PASSWORD}; returns the username. */
    public String create(String firstName, String lastName, String email) {
        String username = "user-" + UUID.randomUUID();
        UserRepresentation user = new UserRepresentation();
        user.setUsername(username);
        user.setEnabled(true);
        user.setFirstName(firstName);
        user.setLastName(lastName);
        user.setEmail(email);
        user.setEmailVerified(true);
        CredentialRepresentation password = new CredentialRepresentation();
        password.setType(CredentialRepresentation.PASSWORD);
        password.setValue(PASSWORD);
        password.setTemporary(false);
        user.setCredentials(List.of(password));
        try (Response response = realm.users().create(user)) {
            CreatedResponseUtil.getCreatedId(response);
        }
        return username;
    }

    public void updateProfile(String username, String firstName, String lastName, String email) {
        UserRepresentation user = realm.users().searchByUsername(username, true).getFirst();
        user.setFirstName(firstName);
        user.setLastName(lastName);
        user.setEmail(email);
        realm.users().get(user.getId()).update(user);
    }

    /** Shortens how long Keycloak's access tokens live, for tests that outlive one. */
    public void setAccessTokenLifespanSeconds(int seconds) {
        var representation = realm.toRepresentation();
        representation.setAccessTokenLifespan(seconds);
        realm.update(representation);
    }
}

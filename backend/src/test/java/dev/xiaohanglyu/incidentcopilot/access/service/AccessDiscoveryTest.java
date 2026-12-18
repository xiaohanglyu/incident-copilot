package dev.xiaohanglyu.incidentcopilot.access.service;

import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserProfile;
import dev.xiaohanglyu.incidentcopilot.access.repository.GrantRepository;
import dev.xiaohanglyu.incidentcopilot.access.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.InsufficientAuthenticationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AccessDiscoveryTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final AccessDiscovery accessDiscovery = new AccessDiscovery(mock(GrantRepository.class), userRepository);

    @Test
    void returnsTheSessionUsersProfile() {
        UUID userId = UUID.randomUUID();
        UserProfile profile = new UserProfile(userId, "Alex", "alex@example.com");
        when(userRepository.findProfile(userId)).thenReturn(Optional.of(profile));

        UserProfile currentProfile = accessDiscovery.findProfile(userId);

        assertThat(currentProfile).isEqualTo(profile);
    }

    @Test
    void rejectsTheSessionWhenItsUserNoLongerExists() {
        UUID userId = UUID.randomUUID();
        when(userRepository.findProfile(userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> accessDiscovery.findProfile(userId))
                .isInstanceOf(InsufficientAuthenticationException.class);
    }
}

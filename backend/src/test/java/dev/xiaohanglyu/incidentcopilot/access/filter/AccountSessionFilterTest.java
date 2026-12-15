package dev.xiaohanglyu.incidentcopilot.access.filter;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountState;
import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.repository.UserRepository;
import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiErrorWriter;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccountSessionFilterTest {

    private static final UUID USER_ID = UUID.randomUUID();

    private final UserRepository userRepository = mock(UserRepository.class);
    private final FilterChain filterChain = mock(FilterChain.class);
    private final AccountSessionFilter filter = new AccountSessionFilter(userRepository,
            new ApiErrorWriter(JsonMapper.builder().build()));

    private MockHttpServletRequest request;
    private MockHttpSession session;
    private MockHttpServletResponse response;

    @BeforeEach
    void createRequest() {
        session = new MockHttpSession();
        request = new MockHttpServletRequest("GET", "/api/v1/me");
        request.setSession(session);
        response = new MockHttpServletResponse();
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void passesAnActiveAccountWhoseSessionVersionMatches() throws Exception {
        signIn(2L);
        when(userRepository.findAccountState(USER_ID)).thenReturn(Optional.of(new AccountState(AccountStatus.ACTIVE, 2L)));

        filter.doFilter(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        assertThat(session.isInvalid()).isFalse();
    }

    @Test
    void refusesADisabledAccountWithUserDisabledAndEndsTheSession() throws Exception {
        signIn(2L);
        when(userRepository.findAccountState(USER_ID))
                .thenReturn(Optional.of(new AccountState(AccountStatus.DISABLED, 3L)));

        filter.doFilter(request, response, filterChain);

        assertRefused(403, "USER_DISABLED");
    }

    @Test
    void refusesASessionFromBeforeTheLastDisableEvenAfterReactivation() throws Exception {
        signIn(2L);
        when(userRepository.findAccountState(USER_ID)).thenReturn(Optional.of(new AccountState(AccountStatus.ACTIVE, 3L)));

        filter.doFilter(request, response, filterChain);

        assertRefused(401, "UNAUTHENTICATED");
    }

    @Test
    void refusesASessionIssuedBeforeSessionVersionsExisted() throws Exception {
        signIn(null);
        when(userRepository.findAccountState(USER_ID)).thenReturn(Optional.of(new AccountState(AccountStatus.ACTIVE, 0L)));

        filter.doFilter(request, response, filterChain);

        assertRefused(401, "UNAUTHENTICATED");
    }

    @Test
    void refusesASessionWhoseUserNoLongerExists() throws Exception {
        signIn(0L);
        when(userRepository.findAccountState(USER_ID)).thenReturn(Optional.empty());

        filter.doFilter(request, response, filterChain);

        assertRefused(401, "UNAUTHENTICATED");
    }

    @Test
    void refusesWithAuthorizationUnavailableWhenTheDatabaseFails() throws Exception {
        signIn(0L);
        when(userRepository.findAccountState(any())).thenThrow(new DataAccessResourceFailureException("down"));

        filter.doFilter(request, response, filterChain);

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).contains("\"code\":\"AUTHORIZATION_UNAVAILABLE\"");
        verify(filterChain, never()).doFilter(any(), any());
    }

    @Test
    void leavesRequestsWithoutASignedInUserToTheRequestRules() throws Exception {
        filter.doFilter(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        verify(userRepository, never()).findAccountState(any());
    }

    @Test
    void skipsRoutesOutsideTheApi() throws Exception {
        signIn(0L);
        MockHttpServletRequest health = new MockHttpServletRequest("GET", "/actuator/health");

        filter.doFilter(health, response, filterChain);

        verify(filterChain).doFilter(health, response);
        verify(userRepository, never()).findAccountState(any());
    }

    private void signIn(Long sessionVersion) {
        Instant now = Instant.now();
        OidcIdToken idToken = OidcIdToken.withTokenValue("id-token").subject("subject").issuedAt(now)
                .expiresAt(now.plusSeconds(60)).build();
        AuthenticatedUser user = new AuthenticatedUser(USER_ID, sessionVersion, List.of(), idToken, null);
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(user, null, List.of()));
    }

    private void assertRefused(int status, String code) throws Exception {
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getContentAsString()).contains("\"code\":\"" + code + "\"");
        assertThat(session.isInvalid()).isTrue();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(filterChain, never()).doFilter(any(), any());
    }
}

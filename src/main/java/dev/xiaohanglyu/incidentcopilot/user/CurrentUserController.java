package dev.xiaohanglyu.incidentcopilot.user;

import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The signed-in user's own profile. The user comes from the session alone; there is no
 * parameter that could select someone else.
 */
@RestController
class CurrentUserController {

    private final UserRepository userRepository;

    CurrentUserController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @GetMapping("/api/v1/me")
    ResponseEntity<UserProfile> getCurrentUser(@AuthenticationPrincipal AuthenticatedUser authenticatedUser) {
        UserProfile profile = userRepository.findProfile(authenticatedUser.userId())
                .orElseThrow(() -> new InsufficientAuthenticationException("The session's user no longer exists"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(profile);
    }
}

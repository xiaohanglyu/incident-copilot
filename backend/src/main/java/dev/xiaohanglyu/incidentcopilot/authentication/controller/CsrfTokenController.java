package dev.xiaohanglyu.incidentcopilot.authentication.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Hands the signed-in frontend the CSRF token it must send on every write, logout
 * included. The token lives in the session, so a new sign-in needs a fresh one.
 */
@RestController
class CsrfTokenController {

    @GetMapping("/api/v1/csrf")
    @PreAuthorize("isAuthenticated()")
    ResponseEntity<CsrfTokenResponse> getCsrfToken(CsrfToken csrfToken) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new CsrfTokenResponse(csrfToken.getHeaderName(), csrfToken.getToken()));
    }

    record CsrfTokenResponse(String headerName, String token) {
    }
}

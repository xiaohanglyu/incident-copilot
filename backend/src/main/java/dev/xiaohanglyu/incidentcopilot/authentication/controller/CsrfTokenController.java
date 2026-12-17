package dev.xiaohanglyu.incidentcopilot.authentication.controller;

import dev.xiaohanglyu.incidentcopilot.authentication.dto.CsrfTokenResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Hands the signed-in frontend the CSRF token it must send on every write, logout
 * included. The token lives in the session, so a new sign-in needs a fresh one.
 */
@RestController
@RequestMapping("/api/v1/csrf")
class CsrfTokenController {

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    ResponseEntity<CsrfTokenResponse> getCsrfToken(CsrfToken csrfToken) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new CsrfTokenResponse(csrfToken.getHeaderName(), csrfToken.getToken()));
    }
}

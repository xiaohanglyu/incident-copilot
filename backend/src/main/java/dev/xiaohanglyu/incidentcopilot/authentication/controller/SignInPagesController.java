package dev.xiaohanglyu.incidentcopilot.authentication.controller;

import dev.xiaohanglyu.incidentcopilot.authentication.config.AuthenticationProperties;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The two pages a browser lands on outside the API: after a failed sign-in and after
 * logout. Both link to the configured provider's sign-in, so a different registration ID
 * needs no edit here.
 */
@RestController
class SignInPagesController {

    private static final String PAGE = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
                <meta charset="utf-8">
                <title>%s · Incident Copilot</title>
            </head>
            <body>
            <h1>%s</h1>
            %s<p><a href="%s">%s</a></p>
            </body>
            </html>
            """;

    private final String signInPath;

    SignInPagesController(AuthenticationProperties properties) {
        // The registration ID is validated to letters, digits and hyphens, so the path
        // needs no HTML escaping.
        this.signInPath = properties.signInPath();
    }

    @GetMapping(path = "/sign-in-error.html", produces = MediaType.TEXT_HTML_VALUE)
    String getSignInErrorPage() {
        return PAGE.formatted("Sign-in failed", "Sign-in did not complete",
                "<p>The sign-in was cancelled or could not be verified. Nothing was changed.</p>\n",
                signInPath, "Try signing in again");
    }

    @GetMapping(path = "/signed-out.html", produces = MediaType.TEXT_HTML_VALUE)
    String getSignedOutPage() {
        return PAGE.formatted("Signed out", "You are signed out", "", signInPath, "Sign in again");
    }
}

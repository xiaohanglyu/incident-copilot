package dev.xiaohanglyu.incidentcopilot.support;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Plays the part of a browser signing in to the backend through Keycloak, or through
 * any provider that sends the browser straight back without a login form.
 *
 * <p>The backend's session cookie is tracked by hand, so a test can read it, replace it,
 * or replay an old one. Keycloak's own cookies live in a separate jar, as they would in
 * a browser. That jar is kept by hand too: Keycloak marks its cookies Secure, which
 * browsers honour on http://localhost but java.net.CookieManager does not. Redirects are never followed automatically: each step's response is
 * something a test may want to assert on.
 */
public final class TestBrowser {

    public static final String SESSION_COOKIE = "SESSION";

    private static final Pattern LOGIN_FORM_ACTION = Pattern
            .compile("<form[^>]*id=\"kc-form-login\"[^>]*?action=\"([^\"]+)\"", Pattern.DOTALL);
    private static final Pattern SESSION_SET_COOKIE = Pattern.compile("^" + SESSION_COOKIE + "=([^;]*)");

    private final URI appBaseUri;
    private final String signInPath;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final Map<String, String> providerCookies = new LinkedHashMap<>();

    private String sessionId;

    public TestBrowser(int appPort) {
        this(appPort, "keycloak");
    }

    /**
     * A browser for a backend whose provider is registered under another ID.
     */
    public TestBrowser(int appPort, String registrationId) {
        this.appBaseUri = URI.create("http://localhost:" + appPort);
        this.signInPath = "/oauth2/authorization/" + registrationId;
    }

    /**
     * The current value of the backend's session cookie, or null when there is none.
     */
    public String sessionId() {
        return sessionId;
    }

    public void useSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    /**
     * Runs the whole sign-in and leaves the browser holding the signed-in session.
     */
    public HttpResponse<String> signIn(String username, String password) {
        URI callbackUri = authenticateAtKeycloak(startSignIn(), username, password);
        HttpResponse<String> callbackResponse = get(callbackUri.toString());
        assertThat(callbackResponse.statusCode()).as("callback status").isEqualTo(302);
        assertThat(location(callbackResponse)).as("callback redirect").doesNotContain("sign-in-error");
        return callbackResponse;
    }

    /**
     * Runs the whole sign-in at a provider that approves without a form, and returns the
     * backend's answer to the callback, whatever it is.
     */
    public HttpResponse<String> signInWithoutForm() {
        return get(approveAtProvider(startSignIn()).toString());
    }

    /**
     * Asks the backend to start a sign-in and returns where it sends the browser.
     */
    public URI startSignIn() {
        HttpResponse<String> response = get(signInPath);
        assertThat(response.statusCode()).as("sign-in start status").isEqualTo(302);
        return URI.create(location(response));
    }

    /**
     * Visits a provider that redirects straight back and returns the callback URI, without
     * visiting it.
     */
    public URI approveAtProvider(URI authorizationUri) {
        HttpResponse<String> response = sendToProvider(HttpRequest.newBuilder(authorizationUri).GET());
        assertThat(response.statusCode()).as("provider approval status").isEqualTo(302);
        return URI.create(location(response));
    }

    /**
     * Signs in at Keycloak and returns the callback URI Keycloak redirects to, without
     * visiting it.
     */
    public URI authenticateAtKeycloak(URI authorizationUri, String username, String password) {
        HttpResponse<String> loginPage = sendToProvider(HttpRequest.newBuilder(authorizationUri).GET());

        if (loginPage.statusCode() == 302) {
            // Keycloak already has a session for this browser and skips the login form.
            return URI.create(location(loginPage));
        }
        Matcher formAction = LOGIN_FORM_ACTION.matcher(loginPage.body());
        assertThat(formAction.find()).as("Keycloak login form").isTrue();
        URI actionUri = URI.create(formAction.group(1).replace("&amp;", "&"));

        String credentials = "username=" + encode(username) + "&password=" + encode(password);
        HttpResponse<String> loginResult = sendToProvider(HttpRequest.newBuilder(actionUri)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(credentials)));
        assertThat(loginResult.statusCode()).as("Keycloak login status").isEqualTo(302);
        return URI.create(location(loginResult));
    }

    /**
     * A GET to the backend, by path or absolute URI, carrying the session cookie.
     */
    public HttpResponse<String> get(String pathOrUri, String... headers) {
        return sendToApp(requestTo(pathOrUri, headers).GET());
    }

    /**
     * A form POST to the backend carrying the session cookie.
     */
    public HttpResponse<String> postForm(String path, String formBody, String... headers) {
        return sendToApp(requestTo(path, headers)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(formBody)));
    }

    /**
     * A request with any method and an optional JSON body, carrying the session cookie.
     */
    public HttpResponse<String> sendJson(String method, String path, String jsonBody, String... headers) {
        HttpRequest.BodyPublisher body = jsonBody == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(jsonBody);
        HttpRequest.Builder request = requestTo(path, headers).method(method, body);

        if (jsonBody != null) {
            request.header("Content-Type", "application/json");
        }
        return sendToApp(request);
    }

    public static String location(HttpResponse<?> response) {
        return response.headers().firstValue("Location").orElse("");
    }

    /**
     * The Set-Cookie header for the session cookie, if the response sent one.
     */
    public static Optional<String> sessionSetCookie(HttpResponse<?> response) {
        return response.headers().allValues("Set-Cookie").stream()
                .filter(header -> header.startsWith(SESSION_COOKIE + "="))
                .findFirst();
    }

    public static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private HttpRequest.Builder requestTo(String pathOrUri, String... headers) {
        URI uri = pathOrUri.startsWith("http") ? URI.create(pathOrUri) : appBaseUri.resolve(pathOrUri);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20));

        if (headers.length > 0) {
            builder.headers(headers);
        }

        if (sessionId != null) {
            builder.header("Cookie", SESSION_COOKIE + "=" + sessionId);
        }
        return builder;
    }

    private HttpResponse<String> sendToProvider(HttpRequest.Builder request) {
        if (!providerCookies.isEmpty()) {
            request.header("Cookie", providerCookies.entrySet().stream()
                    .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
                    .collect(Collectors.joining("; ")));
        }
        HttpResponse<String> response = send(request);
        for (String setCookie : response.headers().allValues("Set-Cookie")) {
            String nameAndValue = setCookie.split(";", 2)[0];
            int separator = nameAndValue.indexOf('=');
            providerCookies.put(nameAndValue.substring(0, separator), nameAndValue.substring(separator + 1));
        }
        return response;
    }

    private HttpResponse<String> sendToApp(HttpRequest.Builder request) {
        HttpResponse<String> response = send(request);
        sessionSetCookie(response).ifPresent(this::rememberSessionCookie);
        return response;
    }

    private void rememberSessionCookie(String setCookie) {
        Matcher value = SESSION_SET_COOKIE.matcher(setCookie);

        if (!value.find()) {
            return;
        }
        boolean isDeletion = value.group(1).isEmpty() || setCookie.contains("Max-Age=0");
        sessionId = isDeletion ? null : value.group(1);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) {
        try {
            return httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}

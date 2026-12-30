package dev.xiaohanglyu.incidentcopilot.support;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.util.JSONObjectUtils;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A small OIDC provider that is not Keycloak: its endpoints sit on other paths, and it
 * signs the user in without a form. It checks what a real provider checks (client
 * credentials, the exact callback, PKCE S256, single-use codes) and can be told to issue
 * a bad token, so a test can prove the backend refuses it.
 *
 * <p>It only ever listens on the loopback address.
 */
public final class FakeOidcProvider implements AutoCloseable {

    public static final String CLIENT_ID = "copilot-web";
    public static final String CLIENT_SECRET = "fake-provider-secret";
    public static final String ACCESS_TOKEN_AUDIENCE = "copilot-api";

    private static final String ISSUER_PATH = "/tenants/acme";
    private static final String ENDPOINT_PATH = ISSUER_PATH + "/oauth2/v1";

    /**
     * One way a token can be wrong. The next sign-in gets it; {@link #reset()} undoes it.
     */
    public enum Tampering {
        NONE,
        ID_TOKEN_SIGNED_BY_UNKNOWN_KEY,
        ACCESS_TOKEN_SIGNED_BY_UNKNOWN_KEY,
        ID_TOKEN_FROM_ANOTHER_ISSUER,
        ACCESS_TOKEN_FROM_ANOTHER_ISSUER,
        ID_TOKEN_FOR_ANOTHER_CLIENT,
        ACCESS_TOKEN_FOR_ANOTHER_AUDIENCE,
        ACCESS_TOKEN_FOR_ANOTHER_SUBJECT,
        ID_TOKEN_WITH_ANOTHER_NONCE
    }

    public record Identity(String subject, String displayName, String email) {
    }

    private record PendingCode(String redirectUri, String nonce, String codeChallenge, Identity identity) {
    }

    private final HttpServer server;
    private final String registrationId;
    private final String issuer;
    private final RSAKey signingKey;
    private final RSAKey unknownKeyWithTheSameId;
    private final Map<String, PendingCode> pendingCodes = new ConcurrentHashMap<>();
    private final Map<String, Identity> issuedAccessTokens = new ConcurrentHashMap<>();
    private final AtomicInteger jwkSetRequests = new AtomicInteger();
    private final AtomicInteger userInfoRequests = new AtomicInteger();

    private volatile Identity identity;
    private volatile Tampering tampering;

    private FakeOidcProvider(String registrationId) throws IOException, JOSEException {
        this.registrationId = registrationId;
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        this.issuer = "http://localhost:" + server.getAddress().getPort() + ISSUER_PATH;
        this.signingKey = new RSAKeyGenerator(2048).keyID("acme-signing-key").generate();
        this.unknownKeyWithTheSameId = new RSAKeyGenerator(2048).keyID("acme-signing-key").generate();
        reset();
        server.createContext(ENDPOINT_PATH + "/authorize", this::authorize);
        server.createContext(ENDPOINT_PATH + "/token", this::issueTokens);
        server.createContext(ENDPOINT_PATH + "/keys", this::serveSigningKeys);
        server.createContext(ENDPOINT_PATH + "/userinfo", this::serveUserInfo);
        server.createContext(ENDPOINT_PATH + "/end-session", exchange -> respond(exchange, 200, "text/plain", "signed out"));
        server.start();
    }

    /**
     * Starts a provider that accepts only the backend's callback for this registration ID.
     */
    public static FakeOidcProvider start(String registrationId) {
        try {
            return new FakeOidcProvider(registrationId);
        } catch (IOException | JOSEException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public String issuer() {
        return issuer;
    }

    public String authorizationUri() {
        return issuer + "/oauth2/v1/authorize";
    }

    public String endSessionUri() {
        return issuer + "/oauth2/v1/end-session";
    }

    /**
     * The backend settings that point at this provider, by property name.
     */
    public Map<String, String> properties() {
        Map<String, String> properties = new LinkedHashMap<>();
        String prefix = "incident-copilot.authentication.";
        properties.put(prefix + "registration-id", registrationId);
        properties.put(prefix + "issuer-uri", issuer);
        properties.put(prefix + "authorization-uri", authorizationUri());
        properties.put(prefix + "token-uri", issuer + "/oauth2/v1/token");
        properties.put(prefix + "jwk-set-uri", issuer + "/oauth2/v1/keys");
        properties.put(prefix + "user-info-uri", issuer + "/oauth2/v1/userinfo");
        properties.put(prefix + "end-session-uri", endSessionUri());
        properties.put(prefix + "client-id", CLIENT_ID);
        properties.put(prefix + "client-secret", CLIENT_SECRET);
        properties.put(prefix + "access-token-audience", ACCESS_TOKEN_AUDIENCE);
        return properties;
    }

    /**
     * The same settings as command-line arguments, for a second backend instance.
     */
    public List<String> arguments() {
        List<String> arguments = new ArrayList<>();
        properties().forEach((name, value) -> arguments.add("--" + name + "=" + value));
        return arguments;
    }

    /**
     * The user the next sign-in approves.
     */
    public void signInAs(Identity identity) {
        this.identity = identity;
    }

    public void tamperWith(Tampering tampering) {
        this.tampering = tampering;
    }

    public void reset() {
        identity = new Identity("acme-user-1", "Alice Chen", "alice@example.com");
        tampering = Tampering.NONE;
    }

    public int jwkSetRequests() {
        return jwkSetRequests.get();
    }

    public int userInfoRequests() {
        return userInfoRequests.get();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void authorize(HttpExchange exchange) throws IOException {
        Map<String, String> query = parseForm(exchange.getRequestURI().getRawQuery());
        String redirectUri = query.getOrDefault("redirect_uri", "");
        boolean isValid = "code".equals(query.get("response_type"))
                && CLIENT_ID.equals(query.get("client_id"))
                && isRegisteredCallback(redirectUri)
                && query.getOrDefault("scope", "").contains("openid")
                && "S256".equals(query.get("code_challenge_method"))
                && !query.getOrDefault("code_challenge", "").isEmpty()
                && query.containsKey("state")
                && query.containsKey("nonce");

        if (!isValid) {
            respond(exchange, 400, "text/plain", "invalid authorization request");
            return;
        }
        String code = UUID.randomUUID().toString();
        pendingCodes.put(code, new PendingCode(redirectUri, query.get("nonce"), query.get("code_challenge"), identity));
        exchange.getResponseHeaders().add("Location", redirectUri + "?code=" + code + "&state="
                + URLEncoder.encode(query.get("state"), StandardCharsets.UTF_8));
        respond(exchange, 302, "text/plain", "");
    }

    private boolean isRegisteredCallback(String redirectUri) {
        URI uri = URI.create(redirectUri);
        return "http".equals(uri.getScheme()) && "localhost".equals(uri.getHost())
                && ("/login/oauth2/code/" + registrationId).equals(uri.getPath()) && uri.getQuery() == null;
    }

    private void issueTokens(HttpExchange exchange) throws IOException {
        Map<String, String> form = parseForm(new String(readBody(exchange), StandardCharsets.UTF_8));

        if (!hasClientCredentials(exchange)) {
            respond(exchange, 401, "application/json", "{\"error\":\"invalid_client\"}");
            return;
        }
        PendingCode pending = pendingCodes.remove(form.getOrDefault("code", ""));
        boolean isValid = pending != null
                && "authorization_code".equals(form.get("grant_type"))
                && pending.redirectUri().equals(form.get("redirect_uri"))
                && pending.codeChallenge().equals(s256(form.getOrDefault("code_verifier", "")));

        if (!isValid) {
            respond(exchange, 400, "application/json", "{\"error\":\"invalid_grant\"}");
            return;
        }
        try {
            String accessToken = accessToken(pending.identity());
            issuedAccessTokens.put(accessToken, pending.identity());
            Map<String, Object> tokens = new LinkedHashMap<>();
            tokens.put("access_token", accessToken);
            tokens.put("id_token", idToken(pending));
            tokens.put("token_type", "Bearer");
            tokens.put("expires_in", 300);
            tokens.put("scope", "openid profile email");
            exchange.getResponseHeaders().add("Cache-Control", "no-store");
            respond(exchange, 200, "application/json", JSONObjectUtils.toJSONString(tokens));
        } catch (JOSEException exception) {
            throw new IOException(exception);
        }
    }

    private boolean hasClientCredentials(HttpExchange exchange) {
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");

        if (authorization == null || !authorization.startsWith("Basic ")) {
            return false;
        }
        String decoded = new String(Base64.getDecoder().decode(authorization.substring(6)), StandardCharsets.UTF_8);
        String[] credentials = decoded.split(":", 2);
        return credentials.length == 2
                && CLIENT_ID.equals(URLDecoder.decode(credentials[0], StandardCharsets.UTF_8))
                && CLIENT_SECRET.equals(URLDecoder.decode(credentials[1], StandardCharsets.UTF_8));
    }

    private String idToken(PendingCode pending) throws JOSEException {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(tampering == Tampering.ID_TOKEN_FROM_ANOTHER_ISSUER ? issuer + "-other" : issuer)
                .subject(pending.identity().subject())
                .audience(tampering == Tampering.ID_TOKEN_FOR_ANOTHER_CLIENT ? "another-client" : CLIENT_ID)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .claim("nonce", tampering == Tampering.ID_TOKEN_WITH_ANOTHER_NONCE ? "another-nonce" : pending.nonce())
                .claim("name", pending.identity().displayName())
                .claim("email", pending.identity().email())
                .build();
        return sign(claims, tampering == Tampering.ID_TOKEN_SIGNED_BY_UNKNOWN_KEY);
    }

    private String accessToken(Identity tokenIdentity) throws JOSEException {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(tampering == Tampering.ACCESS_TOKEN_FROM_ANOTHER_ISSUER ? issuer + "-other" : issuer)
                .subject(tampering == Tampering.ACCESS_TOKEN_FOR_ANOTHER_SUBJECT ? "someone-else" : tokenIdentity.subject())
                .audience(tampering == Tampering.ACCESS_TOKEN_FOR_ANOTHER_AUDIENCE ? "another-api" : ACCESS_TOKEN_AUDIENCE)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .jwtID(UUID.randomUUID().toString())
                .claim("scope", "openid profile email")
                .build();
        return sign(claims, tampering == Tampering.ACCESS_TOKEN_SIGNED_BY_UNKNOWN_KEY);
    }

    private String sign(JWTClaimsSet claims, boolean isUnknownKey) throws JOSEException {
        RSAKey key = isUnknownKey ? unknownKeyWithTheSameId : signingKey;
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private void serveSigningKeys(HttpExchange exchange) throws IOException {
        jwkSetRequests.incrementAndGet();
        respond(exchange, 200, "application/json", new JWKSet(signingKey.toPublicJWK()).toString());
    }

    private void serveUserInfo(HttpExchange exchange) throws IOException {
        userInfoRequests.incrementAndGet();
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        Identity tokenIdentity = authorization == null ? null
                : issuedAccessTokens.get(authorization.replaceFirst("^Bearer ", ""));

        if (tokenIdentity == null) {
            respond(exchange, 401, "application/json", "{\"error\":\"invalid_token\"}");
            return;
        }
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("sub", tokenIdentity.subject());
        profile.put("name", tokenIdentity.displayName());
        profile.put("email", tokenIdentity.email());
        respond(exchange, 200, "application/json", JSONObjectUtils.toJSONString(profile));
    }

    private static String s256(String codeVerifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static Map<String, String> parseForm(String encoded) {
        Map<String, String> values = new LinkedHashMap<>();

        if (encoded == null || encoded.isEmpty()) {
            return values;
        }
        for (String pair : encoded.split("&")) {
            String[] parts = pair.split("=", 2);
            values.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                    parts.length == 2 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "");
        }
        return values;
    }

    private static byte[] readBody(HttpExchange exchange) throws IOException {
        try (InputStream body = exchange.getRequestBody()) {
            return body.readAllBytes();
        }
    }

    private static void respond(HttpExchange exchange, int status, String contentType, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);

        if (bytes.length > 0) {
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }
}

/*
 * Copyright 2026 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package studio.service;

import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.cookie.Cookie;
import io.micronaut.http.cookie.SameSite;
import jakarta.inject.Singleton;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import studio.config.StudioConfig;

/**
 * Stateless HMAC-SHA256 admin session authentication backed by {@code STUDIO_ADMIN_PASSWORD}.
 * Fails closed when no admin password is configured.
 */
@Singleton
public class AdminAuthService {

    public static final String SESSION_COOKIE_NAME = "nb3_admin";
    public static final String PASSWORD_HEADER = "X-Admin-Password";
    private static final Duration SESSION_TTL = Duration.ofHours(24);
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final String configuredPassword;

    public AdminAuthService(StudioConfig config) {
        String raw = config.getAdminPassword();
        this.configuredPassword = raw != null ? raw : "";
    }

    public boolean isConfigured() {
        return !configuredPassword.isEmpty();
    }

    public boolean verifyPassword(String candidate) {
        if (!isConfigured() || candidate == null || candidate.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(
            configuredPassword.getBytes(StandardCharsets.UTF_8),
            candidate.getBytes(StandardCharsets.UTF_8)
        );
    }

    public boolean isAuthenticated(HttpRequest<?> request) {
        if (!isConfigured() || request == null) {
            return false;
        }

        // 1. Signed HttpOnly session cookie
        Cookie cookie = request.getCookies().get(SESSION_COOKIE_NAME);
        if (cookie != null && verifySessionToken(cookie.getValue())) {
            return true;
        }

        // 2. Direct password header (useful for scripts / tests)
        String headerPassword = request.getHeaders().get(PASSWORD_HEADER);
        if (verifyPassword(headerPassword)) {
            return true;
        }

        // 3. HTTP Basic Auth (password portion verified)
        String authHeader = request.getHeaders().get(HttpHeaders.AUTHORIZATION);
        if (authHeader != null && authHeader.regionMatches(true, 0, "Basic ", 0, 6)) {
            try {
                byte[] decoded = Base64.getDecoder().decode(authHeader.substring(6).trim());
                String pair = new String(decoded, StandardCharsets.UTF_8);
                int colon = pair.indexOf(':');
                String pass = colon >= 0 ? pair.substring(colon + 1) : pair;
                if (verifyPassword(pass)) {
                    return true;
                }
            } catch (IllegalArgumentException ignored) {
                return false;
            }
        }

        return false;
    }

    public Cookie createSessionCookie(HttpRequest<?> request) {
        String token = createSessionToken();
        return Cookie.of(SESSION_COOKIE_NAME, token)
            .httpOnly(true)
            .secure(isHttpsRequest(request))
            .sameSite(SameSite.Strict)
            .path("/")
            .maxAge(SESSION_TTL);
    }

    public Cookie clearSessionCookie(HttpRequest<?> request) {
        return Cookie.of(SESSION_COOKIE_NAME, "")
            .httpOnly(true)
            .secure(isHttpsRequest(request))
            .sameSite(SameSite.Strict)
            .path("/")
            .maxAge(Duration.ZERO);
    }

    String createSessionToken() {
        long expiresAt = Instant.now().plus(SESSION_TTL).getEpochSecond();
        String payload = Long.toString(expiresAt);
        String signature = sign(payload);
        return payload + "." + signature;
    }

    boolean verifySessionToken(String token) {
        if (!isConfigured() || token == null || token.isBlank()) {
            return false;
        }
        int dot = token.indexOf('.');
        if (dot <= 0 || dot == token.length() - 1) {
            return false;
        }
        String payload = token.substring(0, dot);
        String providedSig = token.substring(dot + 1);
        long expiresAt;
        try {
            expiresAt = Long.parseLong(payload);
        } catch (NumberFormatException e) {
            return false;
        }
        if (Instant.now().getEpochSecond() > expiresAt) {
            return false;
        }
        String expectedSig = sign(payload);
        return MessageDigest.isEqual(
            expectedSig.getBytes(StandardCharsets.UTF_8),
            providedSig.getBytes(StandardCharsets.UTF_8)
        );
    }

    private String sign(String payload) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            byte[] keyBytes = ("nb3-parallax-admin-session:" + configuredPassword).getBytes(StandardCharsets.UTF_8);
            mac.init(new SecretKeySpec(keyBytes, HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Unable to sign admin session token", e);
        }
    }

    private static boolean isHttpsRequest(HttpRequest<?> request) {
        if (request == null) {
            return false;
        }
        if (request.isSecure()) {
            return true;
        }
        String forwardedProto = request.getHeaders().get("X-Forwarded-Proto");
        return forwardedProto != null && forwardedProto.equalsIgnoreCase("https");
    }
}

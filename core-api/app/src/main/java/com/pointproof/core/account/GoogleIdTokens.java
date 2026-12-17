package com.pointproof.core.account;

import java.security.interfaces.RSAPublicKey;
import java.util.Optional;
import java.util.Set;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Checks a Google ID token from "Sign in with Google" (F3 D4): RS256 signature against Google's published keys,
 * issuer accounts.google.com, audience = our client id, not expired, and {@code email_verified} true.
 */
public class GoogleIdTokens {

    static final String JWKS = "https://www.googleapis.com/oauth2/v3/certs";
    private static final Set<String> ISSUERS = Set.of("accounts.google.com", "https://accounts.google.com");

    private final NimbusJwtDecoder decoder;

    private GoogleIdTokens(NimbusJwtDecoder decoder, String clientId) {
        OAuth2TokenValidator<Jwt> issuer = jwt -> ISSUERS.contains(String.valueOf(jwt.getClaimAsString("iss")))
                ? OAuth2TokenValidatorResult.success() : failure("wrong issuer");
        OAuth2TokenValidator<Jwt> audience = jwt -> jwt.getAudience() != null && jwt.getAudience().contains(clientId)
                ? OAuth2TokenValidatorResult.success() : failure("wrong audience");
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(), issuer, audience));
        this.decoder = decoder;
    }

    public static GoogleIdTokens fromGoogle(String clientId) {
        return new GoogleIdTokens(NimbusJwtDecoder.withJwkSetUri(JWKS).build(), clientId);
    }

    /** For tests: tokens signed by a local key instead of Google's. */
    public static GoogleIdTokens fromKey(RSAPublicKey key, String clientId) {
        return new GoogleIdTokens(NimbusJwtDecoder.withPublicKey(key).build(), clientId);
    }

    /** The verified, lower-case email in the token, or empty when the token or the email is not acceptable. */
    public Optional<String> verifiedEmail(String idToken) {
        try {
            Jwt jwt = decoder.decode(idToken);
            Object verified = jwt.getClaims().get("email_verified");
            String email = jwt.getClaimAsString("email");
            if (email == null || !(Boolean.TRUE.equals(verified) || "true".equals(verified))) {
                return Optional.empty();
            }
            return Optional.of(email.toLowerCase(java.util.Locale.ROOT));
        } catch (JwtException e) {
            return Optional.empty();
        }
    }

    private static OAuth2TokenValidatorResult failure(String why) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", why, null));
    }
}

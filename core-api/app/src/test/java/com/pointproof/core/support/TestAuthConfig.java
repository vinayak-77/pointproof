package com.pointproof.core.support;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import com.pointproof.core.account.EmailSender;
import com.pointproof.core.account.GoogleIdTokens;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Sign-in test doubles (F3): emails are captured instead of logged, and "Google" is a local RSA key. */
@TestConfiguration(proxyBeanMethods = false)
public class TestAuthConfig {

    public static final String GOOGLE_CLIENT = "test-google-client.apps.googleusercontent.com";
    static final KeyPair GOOGLE_KEYS = generate();

    @Bean
    @Primary
    CapturingEmailSender capturingEmailSender() {
        return new CapturingEmailSender();
    }

    @Bean
    @Primary
    GoogleIdTokens testGoogleIdTokens() {
        return GoogleIdTokens.fromKey((RSAPublicKey) GOOGLE_KEYS.getPublic(), GOOGLE_CLIENT);
    }

    /** Keeps the last code sent to each address. */
    public static class CapturingEmailSender implements EmailSender {

        private static final Pattern CODE = Pattern.compile("(\\d{6})");
        private final Map<String, String> lastCode = new ConcurrentHashMap<>();

        @Override
        public void send(String to, String subject, String body) {
            Matcher m = CODE.matcher(body);
            if (m.find()) {
                lastCode.put(to, m.group(1));
            }
        }

        public String lastCode(String email) {
            return lastCode.get(email);
        }
    }

    /** A Google-shaped ID token signed with the test key. */
    public static String googleToken(String email, boolean verified, String audience, String issuer,
            Instant expires) {
        RSAKey jwk = new RSAKey.Builder((RSAPublicKey) GOOGLE_KEYS.getPublic())
                .privateKey((RSAPrivateKey) GOOGLE_KEYS.getPrivate()).keyID("test").build();
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<SecurityContext>(new JWKSet(jwk)));
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(issuer).audience(List.of(audience)).subject("google-1")
                .issuedAt(expires.minusSeconds(3600)).expiresAt(expires).claim("email", email)
                .claim("email_verified", verified).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).keyId("test").build(),
                claims)).getTokenValue();
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            return g.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

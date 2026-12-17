package com.pointproof.core.account;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The one server secret behind sign-in: it signs access tokens (HS256) and keys the HMAC of email codes.
 * A blank or short JWT_SECRET is replaced by a random key at start-up (sessions then end on restart), with a warning.
 */
@Component
public class AuthKeys {

    private static final Logger log = LoggerFactory.getLogger(AuthKeys.class);

    private final SecretKey key;

    public AuthKeys(AuthProperties properties) {
        byte[] secret = properties.jwtSecret() == null ? new byte[0]
                : properties.jwtSecret().getBytes(StandardCharsets.UTF_8);
        if (secret.length < 32) {
            log.warn("JWT_SECRET is not set or shorter than 32 bytes: using a random key, sessions end on restart");
            secret = new byte[32];
            new SecureRandom().nextBytes(secret);
        }
        this.key = new SecretKeySpec(secret, "HmacSHA256");
    }

    public SecretKey signingKey() {
        return key;
    }

    /** HMAC-SHA256 of the text, hex encoded. */
    public String hmac(String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return java.util.HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException(e);
        }
    }
}

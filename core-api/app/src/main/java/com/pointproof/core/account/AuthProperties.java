package com.pointproof.core.account;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Sign-in settings (F3). Every value has a default except the secrets: {@code jwtSecret} signs access tokens and
 * code hashes; {@code googleClientId} turns Google sign-in on.
 */
@ConfigurationProperties("pointproof.auth")
public record AuthProperties(String jwtSecret, Duration accessTtl, Duration refreshTtl, Duration refreshReuseGrace,
        Duration codeTtl, Integer codeMaxAttempts, Integer codesPerEmailPerHour, String googleClientId,
        Integer deletionGraceDays) {

    public AuthProperties {
        accessTtl = accessTtl == null ? Duration.ofMinutes(15) : accessTtl;
        refreshTtl = refreshTtl == null ? Duration.ofDays(30) : refreshTtl;
        refreshReuseGrace = refreshReuseGrace == null ? Duration.ofSeconds(30) : refreshReuseGrace;
        codeTtl = codeTtl == null ? Duration.ofMinutes(10) : codeTtl;
        codeMaxAttempts = codeMaxAttempts == null ? 5 : codeMaxAttempts;
        codesPerEmailPerHour = codesPerEmailPerHour == null ? 5 : codesPerEmailPerHour;
        deletionGraceDays = deletionGraceDays == null ? 7 : deletionGraceDays;
    }

    public boolean googleEnabled() {
        return googleClientId != null && !googleClientId.isBlank();
    }
}

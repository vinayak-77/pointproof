package com.pointproof.core.account;

import java.time.Duration;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Sign-in settings (F3). Every value has a default except the secrets: {@code jwtSecret} signs access tokens and
 * code hashes; {@code googleClientId} turns Google sign-in on.
 *
 * <p>{@code demoEmail} and {@code demoCode} are for the localhost interview demo, where no email is sent: that one
 * address always gets that one code. Both are blank by default, and setting only one stops the app from starting.
 */
@ConfigurationProperties("pointproof.auth")
public record AuthProperties(String jwtSecret, Duration accessTtl, Duration refreshTtl, Duration refreshReuseGrace,
        Duration codeTtl, Integer codeMaxAttempts, Integer codesPerEmailPerHour, String googleClientId,
        Integer deletionGraceDays, String demoEmail, String demoCode) {

    public AuthProperties {
        accessTtl = accessTtl == null ? Duration.ofMinutes(15) : accessTtl;
        refreshTtl = refreshTtl == null ? Duration.ofDays(30) : refreshTtl;
        refreshReuseGrace = refreshReuseGrace == null ? Duration.ofSeconds(30) : refreshReuseGrace;
        codeTtl = codeTtl == null ? Duration.ofMinutes(10) : codeTtl;
        codeMaxAttempts = codeMaxAttempts == null ? 5 : codeMaxAttempts;
        codesPerEmailPerHour = codesPerEmailPerHour == null ? 5 : codesPerEmailPerHour;
        deletionGraceDays = deletionGraceDays == null ? 7 : deletionGraceDays;
        demoEmail = demoEmail == null ? "" : demoEmail.strip().toLowerCase(Locale.ROOT);
        demoCode = demoCode == null ? "" : demoCode.strip();
        if (demoEmail.isEmpty() != demoCode.isEmpty()) {
            throw new IllegalArgumentException("set both pointproof.auth.demo-email and demo-code, or neither");
        }
        if (!demoCode.isEmpty() && !demoCode.matches("\\d{6}")) {
            throw new IllegalArgumentException("pointproof.auth.demo-code must be 6 digits");
        }
    }

    /** The fixed code for the demo address, or null for everyone else and whenever the demo is off. */
    public String demoCodeFor(String email) {
        return !demoEmail.isEmpty() && demoEmail.equals(email) ? demoCode : null;
    }

    public boolean googleEnabled() {
        return googleClientId != null && !googleClientId.isBlank();
    }
}

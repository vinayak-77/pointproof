package com.pointproof.core.beta;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * R1 guard rails. {@code inviteOnly} limits sign-in to the {@code invite} table (on for the beta server, off by
 * default so local development needs no invite). The other values are per-user limits on the endpoints that cost the
 * most to serve.
 */
@ConfigurationProperties("pointproof.beta")
public record BetaProperties(Boolean inviteOnly, Integer recommendPerHour, Integer statementsPerDay,
        Integer feedbackPerDay) {

    public BetaProperties {
        inviteOnly = inviteOnly != null && inviteOnly;
        recommendPerHour = recommendPerHour == null ? 120 : recommendPerHour;
        statementsPerDay = statementsPerDay == null ? 10 : statementsPerDay;
        feedbackPerDay = feedbackPerDay == null ? 10 : feedbackPerDay;
    }
}

package com.pointproof.core.report;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Limits for visitor reports (F4-S2). Defaults: 5 per client per hour, 200 for everyone per day. */
@ConfigurationProperties("pointproof.reports")
public record ReportProperties(Integer perClientPerHour, Integer totalPerDay) {

    public ReportProperties {
        perClientPerHour = perClientPerHour == null ? 5 : perClientPerHour;
        totalPerDay = totalPerDay == null ? 200 : totalPerDay;
    }
}

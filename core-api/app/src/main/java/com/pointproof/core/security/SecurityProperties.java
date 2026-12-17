package com.pointproof.core.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Bearer tokens for the admin API and for the AI service (F2 D5). */
@ConfigurationProperties("pointproof.security")
public record SecurityProperties(String adminToken, String serviceToken) {
}

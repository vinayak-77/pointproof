package com.pointproof.core.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Bearer tokens for the admin API, the AI service (F2 D5) and the web app's server (F4). */
@ConfigurationProperties("pointproof.security")
public record SecurityProperties(String adminToken, String serviceToken, String webToken) {
}

package com.pointproof.core.statement;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** F7: the S3-compatible store that holds uploaded statements until the AI service has parsed them. */
@ConfigurationProperties("pointproof.statements")
public record StatementProperties(String objectStoreUrl, String accessKey, String secretKey, String bucket) {
}

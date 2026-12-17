package com.pointproof.core.account;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class AccountConfig {

    @Bean
    @ConditionalOnMissingBean(EmailSender.class)
    EmailSender emailSender() {
        return new LoggingEmailSender();
    }

    /** Present only when GOOGLE_CLIENT_ID is set; without it Google sign-in answers 404. */
    @Bean
    @ConditionalOnMissingBean(GoogleIdTokens.class)
    @org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("'${pointproof.auth.google-client-id:}' != ''")
    GoogleIdTokens googleIdTokens(AuthProperties properties) {
        return GoogleIdTokens.fromGoogle(properties.googleClientId());
    }
}

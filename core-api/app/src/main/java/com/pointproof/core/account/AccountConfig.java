package com.pointproof.core.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class AccountConfig {

    private static final Logger log = LoggerFactory.getLogger(AccountConfig.class);

    AccountConfig(AuthProperties properties) {
        if (!properties.demoEmail().isEmpty()) {
            log.warn("DEMO SIGN-IN IS ON: one address always gets the same code. Never set DEMO_LOGIN_* on a server");
        }
    }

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

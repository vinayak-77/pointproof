package com.pointproof.core.account;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;

@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class AccountConfig {

    /** Present only when SMTP_HOST is set. Any mailbox with SMTP works, for example Gmail with an app password. */
    @Bean
    @ConditionalOnMissingBean(EmailSender.class)
    @ConditionalOnExpression("'${spring.mail.host:}' != ''")
    EmailSender smtpEmailSender(JavaMailSender mail, @Value("${spring.mail.username:}") String from) {
        return new SmtpEmailSender(mail, from);
    }

    @Bean
    @ConditionalOnMissingBean(EmailSender.class)
    @ConditionalOnExpression("'${spring.mail.host:}' == ''")
    EmailSender loggingEmailSender() {
        return new LoggingEmailSender();
    }

    /** Present only when GOOGLE_CLIENT_ID is set; without it Google sign-in answers 404. */
    @Bean
    @ConditionalOnMissingBean(GoogleIdTokens.class)
    @ConditionalOnExpression("'${pointproof.auth.google-client-id:}' != ''")
    GoogleIdTokens googleIdTokens(AuthProperties properties) {
        return GoogleIdTokens.fromGoogle(properties.googleClientId());
    }
}

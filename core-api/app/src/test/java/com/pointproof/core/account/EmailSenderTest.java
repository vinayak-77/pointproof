package com.pointproof.core.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.pointproof.core.support.ApiException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

class EmailSenderTest {

    private final JavaMailSender mail = mock(JavaMailSender.class);
    private final EmailSender sender = new SmtpEmailSender(mail, "me@example.com");
    private final ApplicationContextRunner app = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
            .withUserConfiguration(AccountConfig.class);

    @Test
    void sendsTheCodeFromTheConfiguredMailbox() {
        sender.send("asha@example.com", "Subject", "Your code is 123456.");

        ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(sent.capture());
        assertThat(sent.getValue().getFrom()).isEqualTo("me@example.com");
        assertThat(sent.getValue().getTo()).containsExactly("asha@example.com");
        assertThat(sent.getValue().getText()).contains("123456");
    }

    @Test
    void aFailedSendTellsTheUserToTryAgain() {
        doThrow(new MailSendException("550 asha@example.com")).when(mail).send(any(SimpleMailMessage.class));

        assertThatThrownBy(() -> sender.send("asha@example.com", "Subject", "Body"))
                .isInstanceOf(ApiException.class).hasMessageContaining("try again")
                .hasMessageNotContaining("asha");
    }

    @Test
    void aMailServerSwitchesFromTheLogToRealEmail() {
        app.withPropertyValues("spring.mail.host=").run(c ->
                assertThat(c).getBean(EmailSender.class).isInstanceOf(LoggingEmailSender.class));
        app.withPropertyValues("spring.mail.host=smtp.example.com", "spring.mail.username=me@example.com").run(c ->
                assertThat(c).getBean(EmailSender.class).isInstanceOf(SmtpEmailSender.class));
    }
}

package com.pointproof.core.account;

/** Sends the sign-in code: {@link SmtpEmailSender} when SMTP_HOST is set, else {@link LoggingEmailSender}. */
public interface EmailSender {

    void send(String to, String subject, String body);
}

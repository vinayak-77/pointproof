package com.pointproof.core.account;

/** Sends the sign-in code. Production needs a real provider (F3 D5); until then {@link LoggingEmailSender}. */
public interface EmailSender {

    void send(String to, String subject, String body);
}

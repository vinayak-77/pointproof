package com.pointproof.core.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Development sender: writes the email to the log instead of sending it, so sign-in works on a laptop with no email
 * provider. The address is masked; the body (with the code) is logged because that is the point in development.
 */
public class LoggingEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailSender.class);

    public LoggingEmailSender() {
        log.warn("email is not sent: LoggingEmailSender writes sign-in codes to this log (development only)");
    }

    @Override
    public void send(String to, String subject, String body) {
        log.info("email to {}: {} | {}", mask(to), subject, body);
    }

    static String mask(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***" + (at < 0 ? "" : email.substring(at));
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}

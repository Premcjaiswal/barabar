package com.barabar.mail;

/** Sends one plain-text email. Implementations: SMTP for real delivery, the log for development. */
public interface Mailer {

    record Email(String to, String subject, String body) {
    }

    void send(Email email);
}

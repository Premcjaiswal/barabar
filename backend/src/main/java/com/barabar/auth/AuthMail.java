package com.barabar.auth;

import com.barabar.config.AppProperties;
import com.barabar.mail.Mailer;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Writes and sends the two account emails. Sending happens only after the database
 * transaction has committed, so an email never refers to a token that was rolled back.
 * A delivery failure is logged and does not fail the request: the user can ask again.
 *
 * Sending is handed to a separate thread. The request therefore takes the same time whether
 * or not an email goes out, so "forgot password" cannot be timed to learn which addresses
 * have accounts.
 *
 * The token is placed in the URL fragment (after #), which browsers do not send to
 * servers, so it stays out of access logs.
 */
@Component
public class AuthMail {

    public record VerifyEmail(String to, String name, String rawToken) {
    }

    public record ResetPassword(String to, String name, String rawToken) {
    }

    private static final Logger log = LoggerFactory.getLogger(AuthMail.class);

    private final Mailer mailer;
    private final String appOrigin;
    private final Executor executor;

    public AuthMail(Mailer mailer, AppProperties properties, @Qualifier("mailExecutor") Executor executor) {
        this.mailer = mailer;
        this.executor = executor;
        this.appOrigin = properties.appOrigin();
    }

    /**
     * This one goes to an address nobody has yet proved they own, so it carries no text chosen
     * by whoever registered: not even the name they typed.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(VerifyEmail event) {
        String link = appOrigin + "/verify-email#t=" + event.rawToken();
        send(new Mailer.Email(
                event.to(),
                "Confirm your email for Barabar",
                """
                Hi,

                Please confirm this email address for your Barabar account:

                %s

                The link works for 24 hours. If you didn't create a Barabar account, you can ignore this email.

                Barabar
                """.formatted(link)));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(ResetPassword event) {
        String link = appOrigin + "/reset-password#t=" + event.rawToken();
        send(new Mailer.Email(
                event.to(),
                "Reset your Barabar password",
                """
                Hi %s,

                Use this link to choose a new password:

                %s

                The link works for 30 minutes and can be used once. If you didn't ask for this, you can ignore this email; your password stays the same.

                Barabar
                """.formatted(event.name(), link)));
    }

    private void send(Mailer.Email email) {
        try {
            executor.execute(() -> deliver(email));
        } catch (RuntimeException e) {
            // The queue is full or the executor is shutting down.
            log.error("Could not queue \"{}\" email ({}).", email.subject(), e.getClass().getSimpleName());
        }
    }

    private void deliver(Mailer.Email email) {
        try {
            mailer.send(email);
        } catch (RuntimeException e) {
            // Only the kind of failure: a mail server's message usually repeats the recipient's address.
            log.error("Could not send \"{}\" email ({}).", email.subject(), e.getClass().getSimpleName());
        }
    }
}

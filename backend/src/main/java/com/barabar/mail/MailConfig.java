package com.barabar.mail;

import com.barabar.config.AppProperties;
import java.util.Arrays;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

@Configuration
public class MailConfig {

    private static final Logger log = LoggerFactory.getLogger(MailConfig.class);

    @Bean
    public Mailer mailer(AppProperties properties, ObjectProvider<JavaMailSender> smtpProvider, Environment environment) {
        if (properties.mail().mode() == AppProperties.Mail.Mode.LOG) {
            // Printing links to the log would let anyone who can read logs take over accounts.
            if (Arrays.asList(environment.getActiveProfiles()).contains("prod")) {
                throw new IllegalStateException("barabar.mail.mode=log is not allowed in production.");
            }
            log.warn("Emails are being written to this log instead of sent (barabar.mail.mode=log).");
            return email -> log.info(
                    "\n----- EMAIL (not sent) -----\nTo: {}\nSubject: {}\n\n{}\n----------------------------",
                    email.to(), email.subject(), email.body());
        }
        JavaMailSender smtp = smtpProvider.getIfAvailable();
        if (smtp == null) {
            throw new IllegalStateException(
                    "No SMTP server is configured (spring.mail.host / SMTP_HOST). Set one, or use MAIL_MODE=log in development.");
        }
        String from = properties.mail().from();
        return email -> {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(email.to());
            message.setSubject(email.subject());
            message.setText(email.body());
            smtp.send(message);
        };
    }
}

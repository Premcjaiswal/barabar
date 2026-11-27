package com.barabar.support;

import com.barabar.mail.Mailer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Test doubles for the two things tests must control: time and outgoing email. */
@TestConfiguration
public class TestSupportConfig {

    @Bean
    @Primary
    public MutableClock testClock() {
        return new MutableClock();
    }

    @Bean
    @Primary
    public RecordingMailer recordingMailer() {
        return new RecordingMailer();
    }

    /** A clock that starts at a fixed instant and moves only when a test says so. */
    public static class MutableClock extends Clock {

        public static final Instant START = Instant.parse("2026-11-25T10:00:00Z");
        private volatile Instant now = START;

        public void reset() {
            now = START;
        }

        public void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    /** Keeps every email instead of sending it, so tests can read the links. */
    public static class RecordingMailer implements Mailer {

        private static final Pattern TOKEN = Pattern.compile("#t=([A-Za-z0-9_-]+)");
        private final List<Email> sent = new CopyOnWriteArrayList<>();

        @Override
        public void send(Email email) {
            sent.add(email);
        }

        public void clear() {
            sent.clear();
        }

        public List<Email> sent() {
            return List.copyOf(sent);
        }

        public Email last() {
            if (sent.isEmpty()) {
                throw new AssertionError("No email was sent");
            }
            return sent.get(sent.size() - 1);
        }

        /** The token from the link in the most recent email. */
        public String lastToken() {
            Matcher matcher = TOKEN.matcher(last().body());
            if (!matcher.find()) {
                throw new AssertionError("No token link in email: " + last().body());
            }
            return matcher.group(1);
        }
    }
}

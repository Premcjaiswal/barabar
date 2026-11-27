package com.barabar.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Time is always read through an injected {@link Clock} so tests can fix it.
 * Timestamps are UTC; "today" for business rules and scheduled jobs uses {@link #BUSINESS_ZONE}.
 */
@Configuration
public class ClockConfig {

    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Kolkata");

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}

package com.barabar.recurring;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Creates the expenses that repeating templates owe. It runs every day at 00:30 Indian time
 * and once when the application starts, so occurrences missed while the server was down are
 * caught up as soon as it is back.
 *
 * Each template is handled in its own transaction: one that fails does not hold up the rest,
 * and it will simply be tried again on the next run.
 */
@Component
public class RecurringJob {

    private static final Logger log = LoggerFactory.getLogger(RecurringJob.class);

    private final RecurringService recurring;

    public RecurringJob(RecurringService recurring) {
        this.recurring = recurring;
    }

    @Scheduled(cron = "0 30 0 * * *", zone = "Asia/Kolkata")
    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        int templates = 0;
        int created = 0;
        for (RecurringService.Due due : recurring.due()) {
            try {
                created += recurring.processDue(due);
                templates++;
            } catch (RuntimeException e) {
                log.error(
                        "Repeating expense {} could not be processed; it will be retried on the next run.",
                        due.recurringId(), e);
            }
        }
        if (templates > 0) {
            log.info("Repeating expenses: looked at {} due template(s), created {} expense(s).", templates, created);
        }
    }
}

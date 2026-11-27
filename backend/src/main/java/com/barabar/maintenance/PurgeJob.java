package com.barabar.maintenance;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the purges every night at 03:15 Indian time, and once when the application starts so
 * that a night the server was down for is caught up.
 *
 * Each circle is erased in its own transaction: one that fails does not hold up the rest and
 * is tried again on the next run. Running the job any number of times is harmless.
 */
@Component
public class PurgeJob {

    private static final Logger log = LoggerFactory.getLogger(PurgeJob.class);

    private final PurgeService purge;

    public PurgeJob(PurgeService purge) {
        this.purge = purge;
    }

    @Scheduled(cron = "0 15 3 * * *", zone = "Asia/Kolkata")
    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        int circles = 0;
        for (long circleId : purge.circlesDue()) {
            try {
                if (purge.purgeCircle(circleId)) {
                    circles++;
                }
            } catch (RuntimeException e) {
                log.error("Deleted circle {} could not be erased; it will be retried on the next run.", circleId, e);
            }
        }
        PurgeService.TokenCounts tokens = new PurgeService.TokenCounts(0, 0, 0);
        try {
            tokens = purge.purgeExpiredTokens();
        } catch (RuntimeException e) {
            log.error("Expired tokens could not be erased; this will be retried on the next run.", e);
        }
        if (circles > 0 || tokens.total() > 0) {
            log.info(
                    "Purge: erased {} deleted circle(s), {} refresh token(s), {} emailed link(s), {} invitation(s).",
                    circles, tokens.refreshTokens(), tokens.authTokens(), tokens.invitations());
        }
    }
}

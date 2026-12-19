package com.autox.favourite;

import com.autox.scheduling.ScheduledTaskCoordinator;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Price drops on favourites, once a day, just after the saved-search alerts so both share Neon's
 * one morning wake. Nothing while {@code AUTOX_FAVOURITES_SYNC_ENABLED} is off. A day missed is
 * covered by the next run, since a drop is measured against the last price told, not yesterday's.
 */
@Component
public class PriceDropJob {

    private static final Logger log = LoggerFactory.getLogger(PriceDropJob.class);

    private final FavouritesProperties properties;
    private final PriceDrops drops;
    private final ScheduledTaskCoordinator coordinator;

    public PriceDropJob(FavouritesProperties properties, PriceDrops drops, ScheduledTaskCoordinator coordinator) {
        this.properties = properties;
        this.drops = drops;
        this.coordinator = coordinator;
    }

    @Scheduled(cron = "${autox.scheduling.price-drop-cron}", zone = "Europe/Paris")
    public void run() {
        if (properties.enabled()) {
            coordinator.runExclusively("price-drops", this::runNow);
        }
    }

    /** One account's failure is logged and does not cost the others theirs. */
    void runNow() {
        int accounts = 0;
        int told = 0;
        for (UUID account : drops.accountsWithDrops()) {
            accounts++;
            try {
                told += drops.notify(account);
            } catch (RuntimeException failure) {
                log.error("Price drops failed for account {}", account, failure);
            }
        }
        log.info("Price drops: {} drop(s) told to {} account(s)", told, accounts);
    }
}

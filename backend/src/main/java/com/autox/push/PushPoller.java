package com.autox.push;

import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Sends what is in the push outbox, on the mail poller's tick (every 30 seconds), and like it
 * touches the database only when there is reason to: a notification was committed here, a retry
 * has come due, or a day has passed ({@code autox.push.idle-check}). With push off, it never does.
 */
@Component
public class PushPoller {

    private static final Logger log = LoggerFactory.getLogger(PushPoller.class);

    static final int BATCH_SIZE = 50;

    private final PushOutbox outbox;
    private final PushSender sender;
    private final PushSignal signal;
    private final PushProperties properties;

    private volatile Instant nextPollAt = Instant.EPOCH;

    public PushPoller(PushOutbox outbox, PushSender sender, PushSignal signal, PushProperties properties) {
        this.outbox = outbox;
        this.sender = sender;
        this.signal = signal;
        this.properties = properties;
    }

    @Scheduled(cron = "${autox.scheduling.outbox-poll-cron}")
    public void tick() {
        boolean waiting = signal.takePushWaiting();
        if (!properties.enabled()) {
            return;
        }
        if (waiting || !Instant.now().isBefore(nextPollAt)) {
            pollNow();
        }
    }

    public int pollNow() {
        List<PushOutbox.Claimed> claimed = outbox.claimDue(BATCH_SIZE);
        claimed.forEach(this::send);
        Instant idle = Instant.now().plus(properties.idleCheck());
        nextPollAt = outbox.nextDueAt().filter(idle::isAfter).orElse(idle);
        return claimed.size();
    }

    private void send(PushOutbox.Claimed push) {
        PushSender.Outcome outcome;
        try {
            outcome = sender.send(new PushSender.Notification(push.token(), push.kind().channel(), push.collapseKey(),
                    push.title(), push.body(), push.data(), push.id().toString()));
        } catch (RuntimeException failure) {
            String detail = failure instanceof PushDeliveryException
                    ? failure.getMessage()
                    : "Unexpected " + failure.getClass().getSimpleName();
            try {
                boolean last = outbox.recordFailure(push.id(), push.attempts(), detail);
                log.warn("Push {} ({}) failed on attempt {}{}: {}", push.id(), push.kind(), push.attempts(),
                        last ? ", the last" : "", detail);
            } catch (RuntimeException unrecorded) {
                log.error("Push {} failed, and the failure could not be recorded", push.id(), unrecorded);
            }
            return;
        }
        try {
            if (outcome == PushSender.Outcome.TOKEN_GONE) {
                outbox.deviceGone(push.deviceId());
                log.info("Push {}: the device's token is no longer valid, device removed", push.id());
            } else {
                outbox.markSent(push.id());
                log.info("Push {} ({}) sent on attempt {}", push.id(), push.kind(), push.attempts());
            }
        } catch (RuntimeException failure) {
            log.error("Push {} was handled but could not be recorded", push.id(), failure);
        }
    }
}

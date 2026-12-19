package com.autox.push;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes the notification to the log instead of sending it: tests, and a machine without the
 * Firebase key. The token is not logged, it is a credential for that phone. Keeps what it was
 * given, so tests can read it.
 */
public class LoggingPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingPushSender.class);

    private final List<Notification> sent = new CopyOnWriteArrayList<>();

    @Override
    public Outcome send(Notification notification) {
        sent.add(notification);
        log.info("Push {} not sent (no Firebase key): [{}] {} — {}", notification.reference(),
                notification.channel(), notification.title(), notification.body());
        return Outcome.SENT;
    }

    /** What was "sent", oldest first. */
    public List<Notification> sent() {
        return List.copyOf(sent);
    }

    public void clear() {
        sent.clear();
    }
}

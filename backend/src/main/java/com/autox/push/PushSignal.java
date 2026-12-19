package com.autox.push;

import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;

/** A transaction here committed a notification: a hint for {@link PushPoller}, as for mail. */
@Component
class PushSignal {

    private final AtomicBoolean waiting = new AtomicBoolean();

    void pushWaiting() {
        waiting.set(true);
    }

    boolean takePushWaiting() {
        return waiting.getAndSet(false);
    }
}

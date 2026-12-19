package com.autox.push;

import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A new message, on the recipient's phones: « Nouveau message », « À propos de : Peugeot 208 ».
 * No message text and no name (D2, D9): the listing's label is public. Tapping it opens the
 * conversation, whose id is the only data.
 *
 * <p>Written in the sender's transaction, with the message. At most one per conversation per
 * person in {@code autox.push.throttle}: a burst of messages is one notification. Nothing at all
 * while the switch is off, or when the person turned message notifications off.
 */
@Service
public class MessagePushNotifier {

    private final PushOutbox outbox;
    private final NotificationSettings settings;
    private final PushProperties properties;

    public MessagePushNotifier(PushOutbox outbox, NotificationSettings settings, PushProperties properties) {
        this.outbox = outbox;
        this.settings = settings;
        this.properties = properties;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void messageSent(UUID conversationId, UUID recipientId, String listingLabel) {
        if (!properties.enabled() || !settings.of(recipientId).messagesPush()) {
            return;
        }
        String collapse = "conversation:" + conversationId;
        if (outbox.queuedSince(recipientId, collapse, properties.throttle())) {
            return;
        }
        outbox.enqueue(new PushOutbox.Draft(recipientId, PushKind.MESSAGE, collapse, "Nouveau message",
                "À propos de : " + listingLabel, Map.of("kind", "MESSAGE", "conversationId", conversationId.toString())));
    }
}
